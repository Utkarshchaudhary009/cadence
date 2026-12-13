package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.ui.screens.ImportContentBottomSheet
import com.example.ui.screens.ProfileAndThemeBottomSheet
import com.example.ui.theme.CadenceTheme
import com.example.ui.theme.ThemeModePreference
import com.example.ui.viewmodel.ActionUiState
import com.example.data.update.UpdateCheckState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1800dp-xhdpi")
class ImportAndProfileSheetsTest {

    @get:Rule
    val compose = createComposeRule()

    private val webUrls = mutableListOf<String>()
    private val pasted = mutableListOf<Triple<String, String, String>>()
    private var clearedErrors = 0
    private var dismissed = 0

    private fun renderImport(state: ActionUiState = ActionUiState.Idle) {
        compose.setContent {
            CadenceTheme {
                ImportContentBottomSheet(
                    importState = state,
                    onDismiss = { dismissed++ },
                    onImportWebUrl = { webUrls += it },
                    onImportDeviceUri = {},
                    onImportPastedText = { t, a, b -> pasted += Triple(t, a, b) },
                    onClearError = { clearedErrors++ }
                )
            }
        }
    }

    @Test
    fun importSheet_webLinkTabImportsUrl() {
        renderImport()

        compose.onNodeWithText("Add to Library").assertIsDisplayed()
        compose.onNodeWithTag("import_url_submit").assertIsNotEnabled()
        compose.onNodeWithTag("import_url_input").performTextInput("https://example.com/essay")
        compose.onNodeWithTag("import_url_submit").assertIsEnabled().performClick()

        assertEquals(listOf("https://example.com/essay"), webUrls)
    }

    @Test
    fun importSheet_fileTabExposesPicker() {
        renderImport()

        compose.onNodeWithTag("import_tab_1").performClick()
        compose.onNodeWithTag("import_pick_file_card").assertIsDisplayed()
    }

    @Test
    fun importSheet_pasteTabCreatesAudioListen() {
        renderImport()

        compose.onNodeWithTag("import_tab_2").performClick()
        compose.onNodeWithTag("import_paste_title").performTextInput("Sunday Notes")
        compose.onNodeWithTag("import_paste_body").performTextInput("This is a long enough note to narrate calmly.")
        compose.onNodeWithTag("import_paste_submit").assertIsEnabled().performClick()

        assertEquals(
            Triple("Sunday Notes", "", "This is a long enough note to narrate calmly."),
            pasted.single()
        )
    }

    @Test
    fun importSheet_pasteSubmitStaysDisabledForTinyBody() {
        renderImport()

        compose.onNodeWithTag("import_tab_2").performClick()
        compose.onNodeWithTag("import_paste_body").performTextInput("Too short")
        compose.onNodeWithTag("import_paste_submit").assertIsNotEnabled()
    }

    @Test
    fun importSheet_errorAndLoadingStatesAreSurfaced() {
        renderImport(ActionUiState.Error("This URL could not be read"))

        compose.onNodeWithText("This URL could not be read").assertIsDisplayed()
        compose.onNodeWithTag("import_tab_1").performClick()
        assertEquals(1, clearedErrors)
    }

    @Test
    fun importSheet_loadingStateReplacesForm() {
        renderImport(ActionUiState.Loading("Fetching and formatting article…"))

        compose.onNodeWithText("Fetching and formatting article…").assertIsDisplayed()
    }

    // ---------------- PROFILE SHEET ----------------

    private val themeSelections = mutableListOf<ThemeModePreference>()
    private val notificationToggles = mutableListOf<Boolean>()
    private var updateChecks = 0
    private var openUpdateSheet = 0
    private var openVoicePicker = 0
    private var signInClicks = 0
    private var signOutClicks = 0
    private var profileDismissed = 0

    private fun renderProfile(
        guest: Boolean = true,
        updateState: UpdateCheckState = UpdateCheckState.Idle,
        signInError: String? = null
    ) {
        compose.setContent {
            CadenceTheme {
                ProfileAndThemeBottomSheet(
                    displayName = "Guest Listener",
                    email = if (guest) null else "reader@example.com",
                    profile = TestData.profile(),
                    currentThemeMode = ThemeModePreference.SYSTEM,
                    libraryCount = 2,
                    offlineCount = 1,
                    activeVoiceName = "Heart",
                    activeVoiceAccent = "American",
                    isGuestMode = guest,
                    signInError = signInError,
                    currentAppVersionLabel = "v1.0.0 (1)",
                    updateState = updateState,
                    updateNotificationsEnabled = true,
                    onCheckForUpdates = { updateChecks++ },
                    onOpenUpdateSheet = { openUpdateSheet++ },
                    onToggleUpdateNotifications = { notificationToggles += it },
                    onSelectThemeMode = { themeSelections += it },
                    onOpenVoicePicker = { openVoicePicker++ },
                    onSignInWithGoogle = { signInClicks++ },
                    onSignOut = { signOutClicks++ },
                    onDismiss = { profileDismissed++ }
                )
            }
        }
    }

    @Test
    fun profileSheet_showsStatsAndSwitchesTheme() {
        renderProfile()

        compose.onNodeWithText("128").assertIsDisplayed()
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNodeWithText("1").assertIsDisplayed()

        compose.onNodeWithTag("theme_mode_1").performClick()
        compose.onNodeWithTag("theme_mode_0").performClick()
        compose.onNodeWithTag("theme_mode_2").performClick()
        assertEquals(
            listOf(ThemeModePreference.DARK, ThemeModePreference.LIGHT, ThemeModePreference.SYSTEM),
            themeSelections
        )
    }

    @Test
    fun profileSheet_voiceRowDismissesAndOpensPicker() {
        renderProfile()

        compose.onNodeWithTag("profile_voice_picker_row").performClick()
        assertEquals(1, profileDismissed)
        assertEquals(1, openVoicePicker)
    }

    @Test
    fun profileSheet_updatesRowChecksAndTogglesNotifications() {
        renderProfile(updateState = UpdateCheckState.Idle)

        compose.onNodeWithTag("profile_check_updates_row").performClick()
        assertEquals(1, updateChecks)

        compose.onNodeWithTag("profile_update_notifications_switch").performClick()
        assertEquals(listOf(false), notificationToggles)
    }

    @Test
    fun profileSheet_availableUpdateOpensUpdateSheet() {
        renderProfile(updateState = UpdateCheckState.UpdateAvailable(TestData.updateInfo()))

        compose.onNodeWithText("New Update Ready").assertIsDisplayed()
        compose.onNodeWithTag("profile_check_updates_row").performClick()
        assertEquals(1, openUpdateSheet)
    }

    @Test
    fun profileSheet_guestCanStartGoogleSignIn() {
        renderProfile(signInError = "Sign in failed earlier")

        compose.onNodeWithText("Sign in failed earlier").assertIsDisplayed()
        compose.onNodeWithTag("profile_google_sign_in_button").performClick()
        assertEquals(1, signInClicks)
    }

    @Test
    fun profileSheet_signedInUserCanSignOut() {
        renderProfile(guest = false)

        compose.onNodeWithText("reader@example.com").assertIsDisplayed()
        compose.onNodeWithTag("sign_out_button").performClick()
        assertEquals(1, signOutClicks)
    }

    @Test
    fun profileSheet_updateStatesRenderSubtitles() {
        renderProfile(updateState = UpdateCheckState.UpToDate)
        compose.onNodeWithText("Up to date · v1.0.0 (1)").assertIsDisplayed()
        assertTrue(updateChecks == 0)
    }
}
