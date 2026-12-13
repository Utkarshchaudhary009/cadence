package com.example.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.theme.CadenceTheme
import com.example.ui.viewmodel.ActionUiState
import com.example.ui.viewmodel.LyricsDisplayMode
import com.example.ui.viewmodel.PlayerUiState
import com.example.ui.viewmodel.SleepTimerOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1600dp-xhdpi")
class NowPlayingScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private var backClicks = 0
    private var playPauseClicks = 0
    private var bookmarkClicks = 0
    private var offlineClicks = 0
    private var lyricsToggleClicks = 0
    private var aiBriefClicks = 0
    private var voicePickerClicks = 0
    private val seeks = mutableListOf<Int>()
    private val seekFractions = mutableListOf<Float>()
    private val chapterSkips = mutableListOf<Int>()
    private val chapterJumps = mutableListOf<Int>()
    private val speeds = mutableListOf<Float>()
    private val sleepSelections = mutableListOf<SleepTimerOption>()

    private fun render(
        state: PlayerUiState = TestData.playerState(),
        bookmarks: List<com.example.data.model.AudioBookmark> = emptyList(),
        offline: Boolean = false,
        aiBrief: ActionUiState = ActionUiState.Idle
    ) {
        compose.setContent {
            CadenceTheme {
                NowPlayingScreen(
                    playerState = state,
                    bookmarks = bookmarks,
                    isOfflineDownloaded = offline,
                    aiBriefState = aiBrief,
                    onNavigateBack = { backClicks++ },
                    onTogglePlayPause = { playPauseClicks++ },
                    onSeekSentence = { seeks += it },
                    onSeekFraction = { seekFractions += it },
                    onSkipChapter = { chapterSkips += it },
                    onJumpChapter = { chapterJumps += it },
                    onChangeSpeed = { speeds += it },
                    onSelectSleepTimer = { sleepSelections += it },
                    onToggleBookmark = { bookmarkClicks++ },
                    onToggleOfflineDownload = { offlineClicks++ },
                    onToggleLyricsMode = { lyricsToggleClicks++ },
                    onGenerateAiBrief = { aiBriefClicks++ },
                    onOpenVoicePicker = { voicePickerClicks++ }
                )
            }
        }
    }

    @Test
    fun transportControls_seekSkipAndTogglePlayback() {
        render()

        compose.onNodeWithTag("player_back_button").performClick()
        compose.onNodeWithTag("player_bookmark_button").performClick()
        compose.onNodeWithTag("player_play_pause_button").performClick()
        compose.onNodeWithTag("player_prev_button").performClick()
        compose.onNodeWithTag("player_next_button").performClick()
        compose.onNodeWithTag("lyrics_sentence_3").performClick()

        compose.onNodeWithTag("player_progress_slider").performSemanticsAction(
            SemanticsActions.SetProgress
        ) { it(0.5f) }

        assertEquals(1, backClicks)
        assertEquals(1, bookmarkClicks)
        assertEquals(1, playPauseClicks)
        assertEquals(listOf(0, 2, 3), seeks)
        assertEquals(1, seekFractions.size)
        assertTrue(seekFractions.single() in 0.45f..0.55f)
    }

    @Test
    fun dockButtons_openSheetsAndRecordSelections() {
        render()

        compose.onNodeWithTag("player_speed_button").performClick()
        compose.onNodeWithTag("speed_option_1.5x").performClick()
        assertEquals(listOf(1.5f), speeds)

        compose.onNodeWithTag("player_sleep_timer_button").performClick()
        compose.onNodeWithText("Sleep Timer").assertIsDisplayed()
        compose.onNodeWithTag("sleep_option_THIRTY_MIN").performClick()
        assertEquals(listOf(SleepTimerOption.THIRTY_MIN), sleepSelections)

        compose.onNodeWithTag("player_lyrics_mode_toggle").performClick()
        compose.onNodeWithTag("player_voice_pill").performClick()
        assertEquals(1, lyricsToggleClicks)
        assertEquals(1, voicePickerClicks)
    }

    @Test
    fun moreSheet_handlesOfflineAiBriefAndChapters() {
        render()

        compose.onNodeWithTag("player_more_button").performClick()
        compose.onNodeWithTag("player_offline_button").performClick()
        assertEquals(1, offlineClicks)

        compose.onNodeWithTag("player_more_button").performClick()
        compose.onNodeWithTag("player_ai_brief_button").performClick()
        assertEquals(1, aiBriefClicks)

        compose.onNodeWithTag("player_more_button").performClick()
        compose.onNodeWithTag("player_open_chapters_row").performClick()
        compose.onNodeWithText("Chapter Two").performClick()
        assertEquals(listOf(1), chapterJumps)
    }

    @Test
    fun chapterHeader_opensChapterSheet() {
        render()

        compose.onNodeWithTag("player_chapter_header").performClick()
        compose.onNodeWithText("Chapter Two").assertIsDisplayed()
        compose.onNodeWithText("Chapter Two").performClick()
        assertEquals(listOf(1), chapterJumps)
    }

    @Test
    fun offlineDocument_showsSavedStateInMoreSheet() {
        render(offline = true)

        compose.onNodeWithTag("player_more_button").performClick()
        compose.onNodeWithText("Saved for offline listening").assertIsDisplayed()
        compose.onNodeWithText("Tap to remove from device storage").assertIsDisplayed()
    }

    @Test
    fun aiBriefBusyState_isReflectedInMoreSheet() {
        render(aiBrief = ActionUiState.Loading("Writing brief"))

        compose.onNodeWithTag("player_more_button").performClick()
        compose.onNodeWithText("Writing 3-min AI brief…").assertIsDisplayed()
        assertTrue(aiBriefClicks == 0)
    }

    @Test
    fun bookmarkedSentence_usesFilledRibbonIcon() {
        val state = TestData.playerState(sentenceIndex = 2)
        render(state = state, bookmarks = listOf(TestData.bookmark(sentenceIndex = 2)))

        compose.onNodeWithContentDescription("Remove highlight").assertIsDisplayed()
        compose.onNodeWithTag("player_bookmark_button").performClick()
        assertEquals(1, bookmarkClicks)
    }

    @Test
    fun unbookmarkedSentence_exposesSaveRibbonIcon() {
        render(state = TestData.playerState(sentenceIndex = 2))

        compose.onNodeWithContentDescription("Save highlight").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove highlight").assertDoesNotExist()
    }

    @Test
    fun fullLyricsMode_hidesCoverStageAndKeepsLyrics() {
        render(state = TestData.playerState(lyricsMode = LyricsDisplayMode.FULL_SCREEN_LYRICS))

        compose.onNodeWithText("Introduction").assertDoesNotExist()
        compose.onNodeWithTag("lyrics_scroll_list").assertIsDisplayed()
    }

    @Test
    fun playerError_isDisplayed() {
        render(state = TestData.playerState().copy(playerError = "Voice download failed"))

        compose.onNodeWithText("Voice download failed").assertIsDisplayed()
    }


    @Test
    fun previousAtFirstSentence_skipsToPreviousChapter() {
        render(state = TestData.playerState(sentenceIndex = 0))

        compose.onNodeWithTag("player_prev_button").performClick()
        assertEquals(listOf(-1), chapterSkips)
        assertTrue(seeks.isEmpty())
    }

    @Test
    fun nextAtLastSentence_skipsToNextChapter() {
        val state = TestData.playerState(sentenceIndex = 4)
        render(state = state)

        compose.onNodeWithTag("player_next_button").performClick()
        assertEquals(listOf(1), chapterSkips)
        assertTrue(seeks.isEmpty())
    }

    @Test
    fun singleChapterDocument_hidesChapterSelector() {
        val single = TestData.document(chapters = listOf(com.example.data.model.AudioChapter("Only", "One chapter body.")))
        render(state = TestData.playerState(document = single, sentences = listOf("One chapter body."), sentenceIndex = 0))

        compose.onNodeWithTag("player_chapter_header").performClick()
        compose.onNodeWithText("Chapter Two").assertDoesNotExist()

        compose.onNodeWithTag("player_more_button").performClick()
        compose.onNodeWithTag("player_open_chapters_row").assertDoesNotExist()
    }

    @Test
    fun playbackSpeedLabel_andSleepLabel_reflectState() {
        render(
            state = TestData.playerState(
                playbackSpeed = 1.5f,
                sleepTimerOption = SleepTimerOption.FIVE_MIN,
                sleepTimerRemainingSeconds = 300
            )
        )

        compose.onNodeWithText("1.5x").assertIsDisplayed()
        compose.onNodeWithText("5:00").assertIsDisplayed()
    }
}
