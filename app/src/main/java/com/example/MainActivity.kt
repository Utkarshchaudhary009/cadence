package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.LocalGuestRepository
import com.example.firebase.configureAppCheck
import com.example.ui.AuthenticatedCadenceApp
import com.example.ui.screens.SignInScreen
import com.example.ui.theme.CadenceTheme
import com.example.ui.theme.ThemeModePreference
import com.example.ui.viewmodel.PendingSharePayload
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val SHARED_URL_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
private const val PREFS_SESSION = "cadence_session_prefs"
private const val KEY_GUEST_MODE = "guest_mode_enabled"

class MainActivity : ComponentActivity() {

    private val _pendingSharePayload = MutableStateFlow<PendingSharePayload?>(null)
    private val pendingSharePayload: StateFlow<PendingSharePayload?> = _pendingSharePayload.asStateFlow()
    private val _pendingOpenUpdate = MutableStateFlow(false)
    private val pendingOpenUpdate: StateFlow<Boolean> = _pendingOpenUpdate.asStateFlow()
    private var openUpdateActionHandled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModels.
        configureAppCheck(this, intent)

        extractSharePayload(intent)?.let { _pendingSharePayload.value = it }
        openUpdateActionHandled = savedInstanceState?.getBoolean(KEY_OPEN_UPDATE_HANDLED) == true
        if (!openUpdateActionHandled) {
            consumeOpenUpdateIntent(intent)
        }

        enableEdgeToEdge()

        setContent {
            val sharedPayload by pendingSharePayload.collectAsStateWithLifecycle()
            val openUpdate by pendingOpenUpdate.collectAsStateWithLifecycle()
            CadenceRoot(
                pendingSharePayload = sharedPayload,
                onConsumeSharePayload = { _pendingSharePayload.value = null },
                openUpdateRequest = openUpdate,
                onConsumeOpenUpdate = { _pendingOpenUpdate.value = false }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        (application as? CadenceApplication)
            ?.appUpdateInstaller
            ?.resumeIfPermissionGranted()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharePayload(intent)?.let { _pendingSharePayload.value = it }
        consumeOpenUpdateIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_OPEN_UPDATE_HANDLED, openUpdateActionHandled)
        super.onSaveInstanceState(outState)
    }

    private fun consumeOpenUpdateIntent(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_UPDATE) {
            _pendingOpenUpdate.value = true
            openUpdateActionHandled = true
            intent.action = null
        }
    }

    private fun extractSharePayload(intent: Intent?): PendingSharePayload? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val mimeType = intent.type.orEmpty().lowercase()

        val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

        if (streamUri != null && (mimeType.contains("pdf") || mimeType.startsWith("text/"))) {
            return PendingSharePayload.SharedFileUri(streamUri)
        }

        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (sharedText.isNotBlank()) {
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()
            val urlMatch = SHARED_URL_REGEX.find(sharedText)?.value
                ?.trimEnd('.', ',', ')', ']', '"', '\'')
            return if (urlMatch != null) {
                PendingSharePayload.SharedUrl(url = urlMatch, subject = subject)
            } else {
                PendingSharePayload.SharedText(text = sharedText, subject = subject)
            }
        }

        return streamUri?.let { PendingSharePayload.SharedFileUri(it) }
    }

    companion object {
        const val ACTION_OPEN_UPDATE = "com.example.cadence.ACTION_OPEN_UPDATE"
        private const val KEY_OPEN_UPDATE_HANDLED = "open_update_action_handled"
    }
}

@Composable
private fun CadenceRoot(
    pendingSharePayload: PendingSharePayload?,
    onConsumeSharePayload: () -> Unit,
    openUpdateRequest: Boolean = false,
    onConsumeOpenUpdate: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences(PREFS_SESSION, Context.MODE_PRIVATE)
    }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var isGuestMode by remember { mutableStateOf(prefs.getBoolean(KEY_GUEST_MODE, false)) }

    fun updateGuestMode(enabled: Boolean) {
        isGuestMode = enabled
        prefs.edit().putBoolean(KEY_GUEST_MODE, enabled).apply()
    }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
            if (auth.currentUser != null) {
                updateGuestMode(false)
            }
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val signedInUser = currentUser
    when {
        signedInUser != null -> {
            key(signedInUser.uid) {
                AuthenticatedCadenceApp(
                    user = signedInUser,
                    pendingSharePayload = pendingSharePayload,
                    onConsumeSharePayload = onConsumeSharePayload,
                    openUpdateRequest = openUpdateRequest,
                    onConsumeOpenUpdate = onConsumeOpenUpdate,
                    onSignedOut = {
                        updateGuestMode(false)
                    }
                )
            }
        }

        isGuestMode -> {
            key(LocalGuestRepository.GUEST_USER_ID) {
                AuthenticatedCadenceApp(
                    user = null,
                    pendingSharePayload = pendingSharePayload,
                    onConsumeSharePayload = onConsumeSharePayload,
                    openUpdateRequest = openUpdateRequest,
                    onConsumeOpenUpdate = onConsumeOpenUpdate,
                    onGuestSignedIn = {
                        updateGuestMode(false)
                        currentUser = Firebase.auth.currentUser
                    }
                )
            }
        }

        else -> {
            CadenceTheme(themeMode = ThemeModePreference.SYSTEM) {
                SignInScreen(
                    onAuthSuccess = {
                        updateGuestMode(false)
                        currentUser = Firebase.auth.currentUser
                    },
                    onSkipSignIn = {
                        updateGuestMode(true)
                    }
                )
            }
        }
    }
}
