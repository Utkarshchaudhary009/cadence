package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.theme.CadenceTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Integration smoke test that boots the real authenticated shell in guest mode
 * (Room-backed LocalGuestRepository) and walks the three primary tabs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1600dp-xhdpi")
class AuthenticatedAppShellTest {

    @get:Rule
    val compose = createComposeRule()

    private fun launchGuestShell() {
        compose.setContent {
            CadenceTheme {
                AuthenticatedCadenceApp(user = null)
            }
        }
        compose.waitUntil(20_000) {
            compose.onAllNodesWithTag("nav_tab_library").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText("Picked for You").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun bottomNavigation_switchesBetweenLibraryDiscoverAndSaved() {
        launchGuestShell()

        compose.onNodeWithTag("nav_tab_discover").performClick()
        compose.onNodeWithText("Free books, deep-dive articles & daily essays").assertIsDisplayed()

        compose.onNodeWithTag("nav_tab_saved").performClick()
        compose.onNodeWithText("No offline downloads yet").assertIsDisplayed()

        compose.onNodeWithTag("nav_tab_library").performClick()
        compose.onNodeWithText("Picked for You").assertIsDisplayed()
    }

    @Test
    fun toolbarOpensImportSheet() {
        launchGuestShell()

        compose.onNodeWithTag("top_import_button").performClick()
        compose.onNodeWithText("Add to Library").assertIsDisplayed()
        compose.onNodeWithText("Turn any web article, PDF, or pasted note into synced audio.").assertIsDisplayed()
        compose.onNodeWithTag("import_tab_1").performClick()
        compose.onNodeWithTag("import_pick_file_card").assertIsDisplayed()
    }

    @Test
    fun profileAvatarOpensSettingsSheet() {
        launchGuestShell()

        compose.onNodeWithTag("profile_avatar_button").performClick()
        compose.onNodeWithText("Guest · Saved on this device").assertIsDisplayed()
        compose.onNodeWithText("Narrator Voice").assertIsDisplayed()
        compose.onNodeWithText("Appearance").assertIsDisplayed()
        compose.onNodeWithText("App Updates").assertIsDisplayed()
    }
}
