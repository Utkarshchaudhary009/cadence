package com.example.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.screens.SignInScreen
import com.example.ui.theme.CadenceTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1200dp-xhdpi")
class SignInScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private var authSuccesses = 0
    private var skips = 0

    @Before
    fun initializeFirebase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId("1:1234567890:android:cadence")
                    .setApiKey("test-api-key")
                    .setProjectId("cadence-test")
                    .build()
            )
        }
    }

    private fun render() {
        compose.setContent {
            CadenceTheme {
                SignInScreen(
                    onAuthSuccess = { authSuccesses++ },
                    onSkipSignIn = { skips++ },
                    clientIdResolver = { null }
                )
            }
        }
    }

    @Test
    fun signIn_offersGuestSkipAndGoogleEntryPoints() {
        render()

        compose.onNodeWithText("Cadence").assertIsDisplayed()
        compose.onNodeWithText("Turn everything you read into a calm daily listen.").assertIsDisplayed()
        compose.onNodeWithTag("skip_sign_in_button").performClick()
        compose.onNodeWithTag("top_skip_sign_in_button").performClick()
        assertEquals(2, skips)
        assertEquals(0, authSuccesses)
    }

    @Test
    fun googleSignInWithoutConfig_showsActionableError() {
        render()

        compose.onNodeWithTag("google_sign_in_button").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(
                androidx.compose.ui.test.hasText(
                    "Google Sign-In configuration missing",
                    substring = true
                )
            ).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
