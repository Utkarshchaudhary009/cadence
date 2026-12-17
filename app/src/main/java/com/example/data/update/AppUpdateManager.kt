package com.example.data.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val UPDATE_TAG = "AppUpdateManager"

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val tagName: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val downloadUrl: String,
    val publishedAt: String,
    val preserveData: Boolean = true,
    val sha256: String = "",
    val apkSizeBytes: Long = 0L
) {
    val versionKey: String
        get() = "$versionCode:${versionName.trim()}"

    val hasInstallableApk: Boolean
        get() = downloadUrl.substringBefore('?').substringBefore('#')
            .endsWith(".apk", ignoreCase = true)

    /**
     * Returns a validated HTTPS URL for opening the release page or APK in a browser.
     */
    val preferredOpenUrl: String
        get() = listOf(releasePageUrl, downloadUrl)
            .map { it.trim() }
            .firstOrNull { AppUpdateParser.isSafeHttpsUrl(it) }
            .orEmpty()
}

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data object UpToDate : UpdateCheckState
    data class UpdateAvailable(
        val info: AppUpdateInfo,
        val bannerDismissed: Boolean = false
    ) : UpdateCheckState
    data object NotConfigured : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

/**
 * Pure parsing & version-comparison utilities so release checking is deterministic and unit-testable.
 */
object AppUpdateParser {

    fun parseManifestJson(rawJson: String): AppUpdateInfo? {
        val json = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val versionName = json.optString("versionName").trim()
        val tagName = json.optString("tagName").trim().ifBlank {
            if (versionName.isNotBlank()) "v$versionName" else ""
        }
        val versionCode = json.optInt("versionCode", 0)
        val releasePageUrl = json.optString("releasePageUrl").trim()
        val downloadUrl = json.optString("downloadUrl").trim()
        val buildType = json.optString("buildType").trim()
        val sha256 = json.optString("sha256").trim().lowercase()
        if (buildType.equals("debug", ignoreCase = true)) return null
        if (sha256.isNotBlank() && !sha256.matches(Regex("^[a-f0-9]{64}$"))) return null
        if (versionName.isBlank() && versionCode <= 0) return null
        if (!isSafeHttpsUrl(releasePageUrl) && !isSafeHttpsUrl(downloadUrl)) return null

        return AppUpdateInfo(
            versionCode = versionCode,
            versionName = versionName.ifBlank { tagName.removePrefix("v") },
            tagName = tagName.ifBlank { "v$versionName" },
            releaseNotes = json.optString("releaseNotes")
                .trim()
                .ifBlank { "Performance improvements, bug fixes, and seamless in-place update." },
            releasePageUrl = releasePageUrl.takeIf { isSafeHttpsUrl(it) } ?: downloadUrl,
            downloadUrl = downloadUrl.takeIf { isSafeHttpsUrl(it) } ?: releasePageUrl,
            publishedAt = json.optString("publishedAt").trim(),
            preserveData = json.optBoolean("preserveData", true),
            sha256 = sha256,
            apkSizeBytes = json.optLong("apkSizeBytes", 0L).coerceAtLeast(0L)
        )
    }

    fun parseGitHubReleaseJson(rawJson: String): AppUpdateInfo? {
        val json = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        if (json.optBoolean("draft", false)) return null

        val tagName = json.optString("tag_name").trim()
        val releasePageUrl = json.optString("html_url").trim()
        if (tagName.isBlank() || !isSafeHttpsUrl(releasePageUrl)) return null

        val cleanVersion = tagName.removePrefix("v").removePrefix("V").trim()
        val body = json.optString("body").trim()
        val publishedAt = json.optString("published_at").trim()

        var apkUrl = ""
        var apkSizeBytes = 0L
        var apkSha256 = ""
        val assets = json.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim().lowercase()
                val url = asset.optString("browser_download_url").trim()
                // Do not select a debug-signed APK for an in-place update.
                if (name.endsWith(".apk") && !name.contains("debug") && isSafeHttpsUrl(url)) {
                    val digest = asset.optString("digest").trim()
                    val assetSha256 = parseSha256Digest(digest)
                    if (digest.isNotBlank() && assetSha256 == null) return null
                    if (apkUrl.isBlank() || name.endsWith("-release.apk")) {
                        apkUrl = url
                        apkSizeBytes = asset.optLong("size", 0L).coerceAtLeast(0L)
                        apkSha256 = assetSha256.orEmpty()
                    }
                }
            }
        }

        val extractedBuildCode = Regex("""Build\s+(\d+)""", RegexOption.IGNORE_CASE)
            .find(body)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: 0

        return AppUpdateInfo(
            versionCode = extractedBuildCode,
            versionName = cleanVersion.ifBlank { tagName },
            tagName = tagName,
            releaseNotes = body.ifBlank { "New Cadence build published on GitHub Releases." },
            releasePageUrl = releasePageUrl,
            downloadUrl = apkUrl.ifBlank { releasePageUrl },
            publishedAt = publishedAt,
            preserveData = true,
            sha256 = apkSha256,
            apkSizeBytes = apkSizeBytes
        )
    }

    private fun parseSha256Digest(raw: String): String? {
        if (raw.isBlank()) return null
        val hex = raw.trim().substringAfter(':', missingDelimiterValue = "").trim()
        if (hex.isEmpty() || !raw.trim().startsWith("sha256:", ignoreCase = true)) return null
        if (!hex.matches(Regex("^[a-fA-F0-9]{64}$"))) return null
        return hex.lowercase()
    }

    fun isNewerVersion(
        remoteVersionCode: Int,
        remoteVersionName: String,
        currentVersionCode: Int,
        currentVersionName: String
    ): Boolean {
        if (remoteVersionCode > 0 && currentVersionCode > 0 && remoteVersionCode != currentVersionCode) {
            return remoteVersionCode > currentVersionCode
        }
        return compareSemver(remoteVersionName, currentVersionName) > 0
    }

    fun compareSemver(remote: String, current: String): Int {
        val rParts = parseVersionSegments(remote)
        val cParts = parseVersionSegments(current)
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r != c) return r.compareTo(c)
        }
        return 0
    }

    private fun parseVersionSegments(raw: String): List<Int> {
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
            .substringBefore("+")
        if (cleaned.isBlank()) return emptyList()
        return cleaned.split(".").map { segment ->
            segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    fun isSafeHttpsUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        return !parsed.host.isNullOrBlank() && parsed.userInfo.isNullOrBlank()
    }
}

/**
 * Release metadata checker and notification manager.
 * APK download, validation, and Android PackageInstaller handoff are owned by AppUpdateInstaller.
 */
class AppUpdateManager(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val currentVersionCode: Int
        get() = BuildConfig.VERSION_CODE

    val currentVersionName: String
        get() = BuildConfig.VERSION_NAME

    val isUpdateSourceConfigured: Boolean
        get() = resolvedManifestUrl().isNotBlank() || resolvedGitHubApiUrl().isNotBlank()

    fun isNotificationsEnabled(): Boolean =
        prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled).apply()
    }

    fun lastCheckedMillis(): Long =
        prefs.getLong(KEY_LAST_CHECKED_MILLIS, 0L)

    fun isBannerDismissedFor(versionKey: String): Boolean =
        prefs.getString(KEY_DISMISSED_VERSION, null) == versionKey

    fun dismissBannerFor(versionKey: String) {
        prefs.edit().putString(KEY_DISMISSED_VERSION, versionKey).apply()
    }

    fun hasShownUpdateDetailsFor(versionKey: String): Boolean =
        prefs.getString(KEY_SHOWN_DETAILS_VERSION, null) == versionKey

    fun markUpdateDetailsShownFor(versionKey: String) {
        prefs.edit().putString(KEY_SHOWN_DETAILS_VERSION, versionKey).apply()
    }

    fun shouldRunAutomaticCheck(minIntervalMillis: Long = AUTO_CHECK_INTERVAL_MILLIS): Boolean {
        if (!isUpdateSourceConfigured) return false
        val last = lastCheckedMillis()
        return System.currentTimeMillis() - last >= minIntervalMillis
    }

    suspend fun checkForUpdates(): UpdateCheckState = withContext(Dispatchers.IO) {
        val manifestUrl = resolvedManifestUrl()
        val githubApiUrl = resolvedGitHubApiUrl()

        if (manifestUrl.isBlank() && githubApiUrl.isBlank()) {
            return@withContext UpdateCheckState.NotConfigured
        }

        var remoteInfo: AppUpdateInfo? = null
        var lastError: String? = null

        if (manifestUrl.isNotBlank()) {
            try {
                val body = fetchUrlText(manifestUrl, acceptHeader = "application/json")
                remoteInfo = AppUpdateParser.parseManifestJson(body)
            } catch (e: Exception) {
                Log.w(UPDATE_TAG, "Manifest check fallback triggered: ${e.message}")
                lastError = e.localizedMessage
            }
        }

        if (remoteInfo == null && githubApiUrl.isNotBlank()) {
            try {
                val body = fetchUrlText(githubApiUrl, acceptHeader = "application/vnd.github+json")
                remoteInfo = AppUpdateParser.parseGitHubReleaseJson(body)
            } catch (e: Exception) {
                Log.w(UPDATE_TAG, "GitHub release check failed: ${e.message}")
                lastError = e.localizedMessage
            }
        }

        if (remoteInfo == null) {
            return@withContext UpdateCheckState.Error(
                lastError ?: "Could not reach release server. Check your internet connection."
            )
        }

        prefs.edit().putLong(KEY_LAST_CHECKED_MILLIS, System.currentTimeMillis()).apply()

        val hasUpdate = AppUpdateParser.isNewerVersion(
            remoteVersionCode = remoteInfo.versionCode,
            remoteVersionName = remoteInfo.versionName,
            currentVersionCode = currentVersionCode,
            currentVersionName = currentVersionName
        )

        if (hasUpdate) {
            maybePostUpdateNotification(remoteInfo)
            UpdateCheckState.UpdateAvailable(
                info = remoteInfo,
                bannerDismissed = isBannerDismissedFor(remoteInfo.versionKey)
            )
        } else {
            UpdateCheckState.UpToDate
        }
    }

    fun openUpdateLink(context: Context, info: AppUpdateInfo): Boolean {
        val targetUrl = info.preferredOpenUrl
        if (!AppUpdateParser.isSafeHttpsUrl(targetUrl)) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse { err ->
            Log.e(UPDATE_TAG, "Failed to open update URL", err)
            false
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun maybePostUpdateNotification(info: AppUpdateInfo) {
        if (!isNotificationsEnabled()) return
        if (!hasNotificationPermission()) return
        if (prefs.getString(KEY_NOTIFIED_VERSION, null) == info.versionKey) return

        fun openUpdateIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_UPDATE
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }

        ensureNotificationChannel()

        val pendingIntent = PendingIntent.getActivity(
            appContext,
            NOTIFICATION_ID,
            openUpdateIntent(appContext),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(appContext.getString(R.string.update_notification_title, info.versionName))
            .setContentText(appContext.getString(R.string.update_notification_body))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "${appContext.getString(R.string.update_notification_body)}\n\n${info.releaseNotes.take(220)}"
                )
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, notification)
            prefs.edit().putString(KEY_NOTIFIED_VERSION, info.versionKey).apply()
        }.onFailure { err ->
            Log.w(UPDATE_TAG, "Could not post update notification: ${err.message}")
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                appContext.getString(R.string.update_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = appContext.getString(R.string.update_channel_description)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun resolvedManifestUrl(): String {
        val url = BuildConfig.UPDATE_MANIFEST_URL.trim()
        return if (AppUpdateParser.isSafeHttpsUrl(url)) url else ""
    }

    private fun resolvedGitHubApiUrl(): String {
        val repo = BuildConfig.UPDATE_REPO.trim().trim('/')
        if (repo.isBlank() || !repo.contains("/")) return ""
        return "https://api.github.com/repos/$repo/releases/latest"
    }

    private fun fetchUrlText(url: String, acceptHeader: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", acceptHeader)
            .header("User-Agent", "Cadence-Android/${BuildConfig.VERSION_NAME}")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Release server returned HTTP ${response.code}")
            }
            return response.body?.string().orEmpty()
        }
    }

    companion object {
        const val PREFS_NAME = "cadence_update_prefs"
        private const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
        private const val KEY_LAST_CHECKED_MILLIS = "last_checked_millis"
        private const val KEY_DISMISSED_VERSION = "dismissed_version"
        private const val KEY_SHOWN_DETAILS_VERSION = "shown_update_details_version"
        private const val KEY_NOTIFIED_VERSION = "notified_version"
        private const val CHANNEL_ID = "cadence_app_updates"
        private const val NOTIFICATION_ID = 4201
        private const val AUTO_CHECK_INTERVAL_MILLIS = 30L * 60L * 1000L // 30 minutes
    }
}
