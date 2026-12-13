package com.example.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.components.EditorialSegmentedBar
import com.example.ui.components.FloatingMiniPlayer
import com.example.ui.theme.CadenceTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1200dp-xhdpi")
class EditorialComponentsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun segmentedBar_reportsTaps() {
        val selections = mutableListOf<Int>()
        compose.setContent {
            CadenceTheme {
                EditorialSegmentedBar(
                    options = listOf("Books", "Deep Dives", "Feeds"),
                    selectedIndex = 0,
                    onSelect = { selections += it },
                    testTagPrefix = "component_segment"
                )
            }
        }

        compose.onNodeWithText("Deep Dives").assertIsDisplayed()
        compose.onNodeWithTag("component_segment_1").performClick()
        compose.onNodeWithTag("component_segment_2").performClick()
        assertEquals(listOf(1, 2), selections)
    }

    @Test
    fun miniPlayer_opensFullPlayerAndTogglesPlayback() {
        var opened = 0
        var toggles = 0
        compose.setContent {
            CadenceTheme {
                FloatingMiniPlayer(
                    playerState = TestData.playerState(isPlaying = true),
                    onOpenPlayer = { opened++ },
                    onTogglePlayPause = { toggles++ }
                )
            }
        }

        compose.onNodeWithTag("mini_player_bar").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Pause narration").assertIsDisplayed()
        compose.onNodeWithTag("mini_player_play_pause").performClick()

        assertEquals(1, opened)
        assertEquals(1, toggles)
    }

    @Test
    fun miniPlayer_bufferingStateIsAnnounced() {
        compose.setContent {
            CadenceTheme {
                FloatingMiniPlayer(
                    playerState = TestData.playerState(isPlaying = true).copy(isBuffering = true),
                    onOpenPlayer = {},
                    onTogglePlayPause = {}
                )
            }
        }

        compose.onNodeWithText("Preparing voice…").assertIsDisplayed()
    }

    @Test
    fun miniPlayer_absentWithoutDocument() {
        compose.setContent {
            CadenceTheme {
                FloatingMiniPlayer(
                    playerState = TestData.playerState().copy(document = null),
                    onOpenPlayer = {},
                    onTogglePlayPause = {}
                )
                Text("no player")
            }
        }

        compose.onNodeWithTag("mini_player_bar").assertDoesNotExist()
        compose.onNodeWithText("no player").assertIsDisplayed()
    }
}
