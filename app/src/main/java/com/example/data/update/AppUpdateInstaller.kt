package com.example.data.update

import android.app.DownloadManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import com.example.BuildConfig
import com.example.CadenceApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

sealed interface AppUpdateInstallState {
    data object Idle : AppUpdateInstallState

    data class Downloading(
        val info: AppUpdateInfo,
        val progressPercent: Int,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val isPaused: Boolean = false
    ) : AppUpdateInstallState

    data class Verifying(val info: AppUpdateInfo) : AppUpdateInstallState

    data class NeedsInstallPermission(
        val info: AppUpdateInfo,
        val apkFile: File
    ) : AppUpdateInstallState

    data class Installing(val info: AppUpdateInfo) : AppUpdateInstallState

    data class WaitingUserConfirmation(val info: AppUpdateInfo) : AppUpdateInstallState

    data class Completed(val info: AppUpdateInfo) : AppUpdateInstallState

    data class Failed(
        val info: AppUpdateInfo,
        val message: String,
        val isSignatureConflict: Boolean = false
    ) : AppUpdateInstallState
}

/**
 * Owns the complete sideload update lifecycle.
 *
 * Android DownloadManager performs the network transfer so downloads can continue while Cadence is
 * backgrounded or its process is recreated. The APK is copied into private app storage, checked
 * against the release checksum (when supplied), and inspected for the expected package/version.
 * PackageInstaller remains the final authority for signing identity and requires the user's normal
 * Android confirmation where the OS demands it.
 */
class AppUpdateInstaller(
    context: Context,
    private val downloadManager: DownloadManager =
        context.applicationContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val updateDirectory = File(appContext.filesDir, "app_updates").apply { mkdirs() }

    private val _state = MutableStateFlow<AppUpdateInstallState>(
        AppUpdateInstallState.Idle
    )
    val state = _state.asStateFlow()

    private var activeInfo: AppUpdateInfo? = null
    private var activeDownloadId: Long = INVALID_DOWNLOAD_ID
    private var activeDownloadFile: File? = null
    private var verifiedApkFile: File? = null
    private var monitorJob: Job? = null

    init {
        restorePendingUpdate()
    }

    fun canRequestPackageInstalls(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.packageManager.canRequestPackageInstalls()
        } else {
            @Suppress("DEPRECATION")
            val installNonMarketApps = Settings.Secure.getInt(
                appContext.contentResolver,
                Settings.Secure.INSTALL_NON_MARKET_APPS,
                0
            )
            installNonMarketApps == 1
        }

    fun buildManageUnknownSourcesIntent(): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun startUpdate(info: AppUpdateInfo) {
        val current = _state.value
        if (current is AppUpdateInstallState.Downloading ||
            current is AppUpdateInstallState.Verifying ||
            current is AppUpdateInstallState.Installing ||
            current is AppUpdateInstallState.WaitingUserConfirmation
        ) return

        if (!info.hasInstallableApk || !AppUpdateParser.isSafeHttpsUrl(info.downloadUrl)) {
            _state.value = AppUpdateInstallState.Failed(
                info = info,
                message = "This release does not contain a valid HTTPS APK. Open the release page instead."
            )
            return
        }

        activeInfo = info
        persistInfo(info)
        // Move out of Idle synchronously so a double tap cannot enqueue two downloads.
        _state.value = AppUpdateInstallState.Verifying(info)
        monitorJob?.cancel()
        monitorJob = scope.launch {
            val cached = cachedApkFile(info)
            if (cached.exists()) {
                _state.value = AppUpdateInstallState.Verifying(info)
                val reusable = try {
                    verifyAndInspectApk(info, cached)
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    false
                }
                if (reusable) {
                    verifiedApkFile = cached
                    continueToInstallOrPermission(info, cached)
                    return@launch
                }
                cached.delete()
            }
            enqueueDownload(info)
        }
    }

    fun cancelUpdate() {
        val current = _state.value
        if (current !is AppUpdateInstallState.Downloading &&
            current !is AppUpdateInstallState.Verifying
        ) return

        monitorJob?.cancel()
        monitorJob = null
        val downloadId = activeDownloadId
        if (downloadId != INVALID_DOWNLOAD_ID) {
            val removed = runCatching { downloadManager.remove(downloadId) }
            if (removed.isFailure) {
                // Keep tracking the task so a failed cancellation cannot orphan a background
                // download; the next cancel attempt can retry removing it.
                Log.w(TAG, "Could not remove active download", removed.exceptionOrNull())
                val info = when (current) {
                    is AppUpdateInstallState.Downloading -> current.info
                    is AppUpdateInstallState.Verifying -> current.info
                }
                val destination = activeDownloadFile
                if (destination != null) {
                    monitorJob = scope.launch { monitorDownload(downloadId, info, destination) }
                }
                return
            }
        }
        activeDownloadFile?.delete()
        activeDownloadId = INVALID_DOWNLOAD_ID
        activeDownloadFile = null
        verifiedApkFile = null
        clearPersistedUpdate(deleteApk = true)
        _state.value = AppUpdateInstallState.Idle
    }

    /** Called from Activity.onResume after the user returns from Android's install-source settings. */
    fun resumeIfPermissionGranted() {
        val current = _state.value as? AppUpdateInstallState.NeedsInstallPermission ?: return
        if (!canRequestPackageInstalls()) return
        // Prevent repeated onResume callbacks from creating parallel PackageInstaller sessions.
        _state.value = AppUpdateInstallState.Verifying(current.info)
        monitorJob?.cancel()
        monitorJob = scope.launch {
            val file = current.apkFile
            if (file.exists()) {
                try {
                    verifyAndInspectApk(current.info, file)
                    verifiedApkFile = file
                    installVerifiedApk(current.info, file)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    file.delete()
                    _state.value = AppUpdateInstallState.Failed(
                        current.info,
                        error.message ?: "The downloaded APK could not be verified."
                    )
                }
            } else {
                monitorJob = null
                _state.value = AppUpdateInstallState.Idle
                startUpdate(current.info)
            }
        }
    }

    internal fun onPackageInstallerResult(
        status: Int,
        message: String?,
        confirmIntent: Intent?
    ) {
        val info = activeInfo ?: readPersistedInfo() ?: return
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION &&
            status != PackageInstaller.STATUS_SUCCESS &&
            status != PackageInstaller.STATUS_FAILURE_ABORTED
        ) {
            // Keep the verified APK as a retry cache, but don't auto-create another installer
            // session if Cadence is relaunched after a terminal installer failure.
            clearPersistedUpdate(deleteApk = false)
        }
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                prefs.edit().putBoolean(KEY_INSTALLER_PENDING, true).apply()
                _state.value = AppUpdateInstallState.WaitingUserConfirmation(info)
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { appContext.startActivity(confirmIntent) }
                        .onFailure { error ->
                            Log.w(TAG, "Could not open Android's update confirmation", error)
                            clearPersistedUpdate(deleteApk = false)
                            _state.value = AppUpdateInstallState.Failed(
                                info,
                                "Android is ready to confirm the update, but its confirmation screen could not be opened. Retry from Cadence."
                            )
                        }
                } else {
                    clearPersistedUpdate(deleteApk = false)
                    _state.value = AppUpdateInstallState.Failed(
                        info,
                        "Android did not provide the update confirmation screen. Retry from Cadence."
                    )
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                clearPersistedUpdate(deleteApk = true)
                _state.value = AppUpdateInstallState.Completed(info)
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                // Keep the verified APK for a quick retry. Android may report this when the
                // user declines the installer or when an OS/package-verification step blocks it.
                clearPersistedUpdate(deleteApk = false)
                _state.value = AppUpdateInstallState.Failed(
                    info,
                    message?.takeIf { it.isNotBlank() }
                        ?: "Installation was cancelled or blocked by Android. You can retry the update."
                )
            }

            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                _state.value = AppUpdateInstallState.Failed(
                    info = info,
                    message = "Android rejected this update because its signing key does not match the installed Cadence build. Do not uninstall the app if you need to keep its local data. Publish the next APK using the same persistent release key.",
                    isSignatureConflict = true
                )
            }

            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                _state.value = AppUpdateInstallState.Failed(
                    info,
                    "There is not enough free storage to install this update."
                )
            }

            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                _state.value = AppUpdateInstallState.Failed(
                    info,
                    "This APK is not compatible with this Android version or device."
                )
            }

            PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                _state.value = AppUpdateInstallState.Failed(
                    info,
                    "Android or device policy blocked this installation. Review your device's install permissions."
                )
            }

            else -> {
                _state.value = AppUpdateInstallState.Failed(
                    info,
                    message?.takeIf { it.isNotBlank() }
                        ?: "Android could not complete the update (installer code $status)."
                )
            }
        }
    }

    private suspend fun enqueueDownload(info: AppUpdateInfo) = withContext(Dispatchers.IO) {
        try {
            val externalDirectory = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: throw IllegalStateException("Android could not access app download storage.")
            if (!externalDirectory.exists() && !externalDirectory.mkdirs()) {
                throw IllegalStateException("Could not create the update download directory.")
            }

            val downloadFile = File(externalDirectory, downloadFileName(info))
            downloadFile.delete()

            activeInfo = info
            activeDownloadId = INVALID_DOWNLOAD_ID
            activeDownloadFile = downloadFile
            verifiedApkFile = null
            prefs.edit()
                .putString(KEY_INFO, info.toStoredJson())
                .putLong(KEY_DOWNLOAD_ID, INVALID_DOWNLOAD_ID)
                .putString(KEY_DOWNLOAD_FILE, downloadFile.absolutePath)
                .putString(KEY_APK_PATH, null)
                .remove(KEY_INSTALLER_PENDING)
                .apply()

            val request = DownloadManager.Request(Uri.parse(info.downloadUrl))
                .setTitle("Cadence update ${info.versionName}")
                .setDescription("Downloading the latest Cadence build")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationUri(Uri.fromFile(downloadFile))
                .addRequestHeader("User-Agent", "Cadence-Android/${BuildConfig.VERSION_NAME}")

            val id = downloadManager.enqueue(request)
            activeDownloadId = id
            prefs.edit().putLong(KEY_DOWNLOAD_ID, id).apply()

            _state.value = AppUpdateInstallState.Downloading(
                info = info,
                progressPercent = 0,
                bytesDownloaded = 0L,
                totalBytes = info.apkSizeBytes
            )
            monitorJob = scope.launch { monitorDownload(id, info, downloadFile) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Could not enqueue APK download", error)
            activeDownloadFile?.delete()
            clearPersistedUpdate(deleteApk = false)
            _state.value = AppUpdateInstallState.Failed(
                info,
                error.message ?: "Could not start the update download."
            )
        }
    }

    private suspend fun monitorDownload(
        downloadId: Long,
        info: AppUpdateInfo,
        destination: File
    ) {
        while (currentCoroutineContext().isActive) {
            val snapshot = try {
                queryDownload(downloadId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Could not query download status", error)
                failDownload(
                    info,
                    destination,
                    "Android could not report the download progress. Retry the update."
                )
                return
            }
            if (snapshot == null) {
                failDownload(info, destination, "Android's download task is no longer available. Retry the update.")
                return
            }

            val total = snapshot.totalBytes.takeIf { it > 0L } ?: info.apkSizeBytes
            val percent = if (total > 0L) {
                ((snapshot.downloadedBytes * 100L) / total).toInt().coerceIn(0, 100)
            } else 0

            when (snapshot.status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    finishDownload(downloadId, info, destination, snapshot.downloadedBytes, total)
                    return
                }

                DownloadManager.STATUS_FAILED -> {
                    failDownload(
                        info,
                        destination,
                        downloadFailureMessage(snapshot.reason)
                    )
                    return
                }

                else -> {
                    _state.value = AppUpdateInstallState.Downloading(
                        info = info,
                        progressPercent = percent,
                        bytesDownloaded = snapshot.downloadedBytes,
                        totalBytes = total,
                        isPaused = snapshot.status == DownloadManager.STATUS_PAUSED
                    )
                }
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    private data class DownloadSnapshot(
        val status: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val reason: Int
    )

    private fun queryDownload(id: Long): DownloadSnapshot? {
        val cursor = downloadManager.query(DownloadManager.Query().setFilterById(id)) ?: return null
        cursor.use {
            if (!it.moveToFirst()) return null
            return DownloadSnapshot(
                status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                downloadedBytes = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                totalBytes = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
                reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            )
        }
    }

    private suspend fun finishDownload(
        downloadId: Long,
        info: AppUpdateInfo,
        sourceFile: File,
        downloadedBytes: Long,
        reportedTotalBytes: Long
    ) = withContext(Dispatchers.IO) {
        try {
            if (!sourceFile.exists() || sourceFile.length() <= 0L) {
                throw IllegalStateException("The downloaded APK file is empty.")
            }
            if (info.apkSizeBytes > 0L && sourceFile.length() != info.apkSizeBytes) {
                throw IllegalStateException("The downloaded file size does not match the published release.")
            }
            if (reportedTotalBytes > 0L && downloadedBytes != reportedTotalBytes) {
                throw IllegalStateException("The APK download did not finish completely.")
            }

            val finalFile = cachedApkFile(info)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(finalFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    output.fd.sync()
                }
            }
            _state.value = AppUpdateInstallState.Verifying(info)
            verifyAndInspectApk(info, finalFile)

            verifiedApkFile = finalFile
            activeDownloadId = INVALID_DOWNLOAD_ID
            activeDownloadFile = null
            prefs.edit()
                .putLong(KEY_DOWNLOAD_ID, INVALID_DOWNLOAD_ID)
                .putString(KEY_DOWNLOAD_FILE, null)
                .putString(KEY_APK_PATH, finalFile.absolutePath)
                .apply()
            runCatching { downloadManager.remove(downloadId) }
            sourceFile.delete()
            continueToInstallOrPermission(info, finalFile)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Downloaded APK failed validation", error)
            sourceFile.delete()
            cachedApkFile(info).delete()
            runCatching { downloadManager.remove(downloadId) }
            clearPersistedUpdate(deleteApk = false)
            _state.value = AppUpdateInstallState.Failed(
                info,
                error.message ?: "The downloaded APK could not be verified."
            )
        }
    }

    private suspend fun verifyAndInspectApk(info: AppUpdateInfo, apkFile: File) =
        withContext(Dispatchers.IO) {
            if (!apkFile.exists() || apkFile.length() <= 0L) {
                throw IllegalStateException("The APK file is missing or empty.")
            }

            if (info.apkSizeBytes > 0L && apkFile.length() != info.apkSizeBytes) {
                throw IllegalStateException("APK size does not match the published release.")
            }

            if (info.sha256.isNotBlank() && !verifySha256(apkFile, info.sha256)) {
                throw IllegalStateException("SHA-256 verification failed. The downloaded file was discarded.")
            }

            @Suppress("DEPRECATION")
            val parseFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            @Suppress("DEPRECATION")
            val archivedInfo = appContext.packageManager.getPackageArchiveInfo(
                apkFile.absolutePath,
                parseFlags
            ) ?: throw IllegalStateException("Android could not read this APK package.")

            if (archivedInfo.packageName != appContext.packageName) {
                throw IllegalStateException("This APK belongs to a different application package.")
            }

            @Suppress("DEPRECATION")
            val archivedVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archivedInfo.longVersionCode
            } else {
                archivedInfo.versionCode.toLong()
            }
            if (info.versionCode > 0 && archivedVersion != info.versionCode.toLong()) {
                throw IllegalStateException("The APK version does not match the release manifest.")
            }
            if (info.versionCode <= 0 && info.versionName.isNotBlank()) {
                val archivedName = archivedInfo.versionName.orEmpty()
                    .trim()
                    .removePrefix("v")
                    .removePrefix("V")
                val expectedName = info.versionName.trim()
                    .removePrefix("v")
                    .removePrefix("V")
                if (archivedName.isBlank() ||
                    AppUpdateParser.compareSemver(archivedName, expectedName) != 0
                ) {
                    throw IllegalStateException("The APK version does not match the release manifest.")
                }
            }

            val installed = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            @Suppress("DEPRECATION")
            val installedVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                installed.longVersionCode
            } else {
                installed.versionCode.toLong()
            }
            if (archivedVersion <= installedVersion) {
                throw IllegalStateException("This release is not newer than the installed Cadence version.")
            }
        }

    private fun continueToInstallOrPermission(info: AppUpdateInfo, apkFile: File) {
        if (!canRequestPackageInstalls()) {
            _state.value = AppUpdateInstallState.NeedsInstallPermission(info, apkFile)
        } else {
            installVerifiedApk(info, apkFile)
        }
    }

    private fun installVerifiedApk(info: AppUpdateInfo, apkFile: File) {
        activeInfo = info
        verifiedApkFile = apkFile
        _state.value = AppUpdateInstallState.Installing(info)
        persistInfo(info)
        prefs.edit().putString(KEY_APK_PATH, apkFile.absolutePath).apply()

        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appContext.packageName)
            setSize(apkFile.length())
        }

        var session: PackageInstaller.Session? = null
        try {
            val sessionId = installer.createSession(params)
            val openedSession = installer.openSession(sessionId)
            session = openedSession
            FileInputStream(apkFile).use { input ->
                openedSession.openWrite("cadence_update.apk", 0L, apkFile.length()).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    openedSession.fsync(output)
                }
            }

            val callback = Intent(appContext, AppUpdateInstallReceiver::class.java).apply {
                action = ACTION_INSTALL_RESULT
            }
            val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val statusIntent = PendingIntent.getBroadcast(
                appContext,
                sessionId,
                callback,
                pendingFlags
            )
            // Persist before commit: the status callback can arrive after process recreation.
            prefs.edit().putBoolean(KEY_INSTALLER_PENDING, true).apply()
            openedSession.commit(statusIntent.intentSender)
        } catch (error: Exception) {
            prefs.edit().putBoolean(KEY_INSTALLER_PENDING, false).apply()
            runCatching { session?.abandon() }
            Log.e(TAG, "PackageInstaller session failed", error)
            _state.value = AppUpdateInstallState.Failed(
                info,
                error.message ?: "Could not prepare Android's package installer."
            )
        } finally {
            runCatching { session?.close() }
        }
    }

    private fun restorePendingUpdate() {
        val info = readPersistedInfo() ?: return
        activeInfo = info

        if (info.versionCode > 0 && BuildConfig.VERSION_CODE >= info.versionCode) {
            clearPersistedUpdate(deleteApk = true)
            _state.value = AppUpdateInstallState.Completed(info)
            return
        }

        activeDownloadId = prefs.getLong(KEY_DOWNLOAD_ID, INVALID_DOWNLOAD_ID)
        activeDownloadFile = prefs.getString(KEY_DOWNLOAD_FILE, null)?.let(::File)
        verifiedApkFile = prefs.getString(KEY_APK_PATH, null)?.let(::File)

        // A PackageInstaller session may already be awaiting Android's confirmation UI. Never
        // create a second install session when the app process is recreated at this point.
        if (prefs.getBoolean(KEY_INSTALLER_PENDING, false)) {
            _state.value = AppUpdateInstallState.WaitingUserConfirmation(info)
            return
        }

        var restoredDownloadId = activeDownloadId
        val restoredDownloadFile = activeDownloadFile
        if (restoredDownloadId == INVALID_DOWNLOAD_ID && restoredDownloadFile != null) {
            findDownloadIdForFile(restoredDownloadFile)?.let { recoveredId ->
                restoredDownloadId = recoveredId
                activeDownloadId = recoveredId
                prefs.edit().putLong(KEY_DOWNLOAD_ID, recoveredId).apply()
            }
        }
        if (restoredDownloadId != INVALID_DOWNLOAD_ID && restoredDownloadFile != null) {
            _state.value = AppUpdateInstallState.Downloading(
                info = info,
                progressPercent = 0,
                bytesDownloaded = 0L,
                totalBytes = info.apkSizeBytes
            )
            monitorJob = scope.launch {
                monitorDownload(restoredDownloadId, info, restoredDownloadFile)
            }
            return
        }

        val apkFile = verifiedApkFile
        if (apkFile != null && apkFile.exists()) {
            monitorJob = scope.launch {
                _state.value = AppUpdateInstallState.Verifying(info)
                runCatching { verifyAndInspectApk(info, apkFile) }
                    .onSuccess { continueToInstallOrPermission(info, apkFile) }
                    .onFailure { error ->
                        apkFile.delete()
                        clearPersistedUpdate(deleteApk = false)
                        _state.value = AppUpdateInstallState.Failed(
                            info,
                            error.message ?: "The saved update file could not be verified. Retry the download."
                        )
                    }
            }
        } else {
            clearPersistedUpdate(deleteApk = false)
            _state.value = AppUpdateInstallState.Failed(
                info,
                "The previous update download is no longer available. Download it again."
            )
        }
    }

    private fun findDownloadIdForFile(file: File): Long? {
        val targetUri = Uri.fromFile(file).toString()
        val query = DownloadManager.Query().setFilterByStatus(
            DownloadManager.STATUS_PENDING or
                DownloadManager.STATUS_RUNNING or
                DownloadManager.STATUS_PAUSED
        )
        val cursor = runCatching { downloadManager.query(query) }.getOrNull() ?: return null
        cursor.use {
            val idIndex = it.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val uriIndex = it.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)
            while (it.moveToNext()) {
                val localUri = it.getString(uriIndex) ?: continue
                if (localUri == targetUri || localUri == file.absolutePath) {
                    return it.getLong(idIndex)
                }
            }
        }
        return null
    }

    private fun failDownload(info: AppUpdateInfo, file: File, message: String) {
        file.delete()
        activeDownloadId.takeIf { it != INVALID_DOWNLOAD_ID }?.let {
            runCatching { downloadManager.remove(it) }
        }
        activeDownloadId = INVALID_DOWNLOAD_ID
        activeDownloadFile = null
        clearPersistedUpdate(deleteApk = false)
        _state.value = AppUpdateInstallState.Failed(info, message)
    }

    private fun downloadFailureMessage(reason: Int): String = when (reason) {
        DownloadManager.ERROR_CANNOT_RESUME -> "The download could not resume. Retry the update."
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Android could not find the download storage."
        DownloadManager.ERROR_FILE_ERROR -> "Android could not save the APK. Check available storage."
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "GitHub returned an incomplete download. Retry the update."
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "There is not enough storage to download this update."
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "The release download redirected too many times."
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "GitHub returned an unsupported download response."
        else -> "The APK download failed (DownloadManager code $reason). Check your connection and retry."
    }

    private fun cachedApkFile(info: AppUpdateInfo): File =
        File(updateDirectory, "cadence-${info.versionCode}-${safeFileToken(info.versionName)}.apk")

    private fun downloadFileName(info: AppUpdateInfo): String =
        "cadence-${info.versionCode}-${safeFileToken(info.versionName)}.download"

    private fun safeFileToken(raw: String): String =
        raw.filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }.take(32)
            .ifBlank { "update" }

    private fun verifySha256(file: File, expectedHex: String): Boolean {
        if (!expectedHex.matches(Regex("^[a-fA-F0-9]{64}$"))) return false
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expectedHex, ignoreCase = true)
    }

    private fun persistInfo(info: AppUpdateInfo) {
        prefs.edit().putString(KEY_INFO, info.toStoredJson()).apply()
    }

    private fun readPersistedInfo(): AppUpdateInfo? =
        prefs.getString(KEY_INFO, null)?.let(::parseStoredInfo)

    private fun clearPersistedUpdate(deleteApk: Boolean) {
        val path = prefs.getString(KEY_APK_PATH, null)
        val downloadPath = prefs.getString(KEY_DOWNLOAD_FILE, null)
        prefs.edit()
            .remove(KEY_INFO)
            .putLong(KEY_DOWNLOAD_ID, INVALID_DOWNLOAD_ID)
            .remove(KEY_DOWNLOAD_FILE)
            .remove(KEY_APK_PATH)
            .remove(KEY_INSTALLER_PENDING)
            .apply()
        if (deleteApk) {
            path?.let { runCatching { File(it).delete() } }
            downloadPath?.let { runCatching { File(it).delete() } }
        }
        activeInfo = null
        activeDownloadId = INVALID_DOWNLOAD_ID
        activeDownloadFile = null
        verifiedApkFile = null
    }

    private fun AppUpdateInfo.toStoredJson(): String = JSONObject()
        .put("versionCode", versionCode)
        .put("versionName", versionName)
        .put("tagName", tagName)
        .put("releaseNotes", releaseNotes)
        .put("releasePageUrl", releasePageUrl)
        .put("downloadUrl", downloadUrl)
        .put("publishedAt", publishedAt)
        .put("preserveData", preserveData)
        .put("sha256", sha256)
        .put("apkSizeBytes", apkSizeBytes)
        .toString()

    private fun parseStoredInfo(raw: String): AppUpdateInfo? = runCatching {
        val json = JSONObject(raw)
        AppUpdateInfo(
            versionCode = json.optInt("versionCode"),
            versionName = json.optString("versionName"),
            tagName = json.optString("tagName"),
            releaseNotes = json.optString("releaseNotes"),
            releasePageUrl = json.optString("releasePageUrl"),
            downloadUrl = json.optString("downloadUrl"),
            publishedAt = json.optString("publishedAt"),
            preserveData = json.optBoolean("preserveData", true),
            sha256 = json.optString("sha256"),
            apkSizeBytes = json.optLong("apkSizeBytes", 0L)
        )
    }.getOrNull()

    companion object {
        private const val TAG = "AppUpdateInstaller"
        private const val PREFS_NAME = "cadence_update_install"
        private const val KEY_INFO = "pending_update_info"
        private const val KEY_DOWNLOAD_ID = "download_id"
        private const val KEY_DOWNLOAD_FILE = "download_file"
        private const val KEY_APK_PATH = "verified_apk_path"
        private const val KEY_INSTALLER_PENDING = "installer_pending"
        private const val POLL_INTERVAL_MS = 600L
        private const val INVALID_DOWNLOAD_ID = -1L
        const val ACTION_INSTALL_RESULT = "com.aistudio.cadence.ACTION_APP_UPDATE_INSTALL_RESULT"
    }
}

class AppUpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AppUpdateInstaller.ACTION_INSTALL_RESULT) return

        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        @Suppress("DEPRECATION")
        val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

        val app = context.applicationContext as? CadenceApplication ?: return
        app.appUpdateInstaller.onPackageInstallerResult(status, message, confirmIntent)
    }
}
