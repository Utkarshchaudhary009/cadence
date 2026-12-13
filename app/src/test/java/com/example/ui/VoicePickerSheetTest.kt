package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.data.pybook.PyBookVoice
import com.example.ui.screens.VoicePickerBottomSheet
import com.example.ui.theme.CadenceTheme
import com.example.ui.viewmodel.DataUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1600dp-xhdpi")
class VoicePickerSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private var ensures = 0
    private var retries = 0
    private val previewed = mutableListOf<String>()
    private val voiceEvents = mutableListOf<String>()
    private val selected = mutableListOf<String>()
    private var dismissed = 0

    private fun render(state: DataUiState<List<PyBookVoice>>) {
        compose.setContent {
            CadenceTheme {
                VoicePickerBottomSheet(
                    voicesState = state,
                    selectedVoiceId = "af_heart",
                    previewingVoiceId = null,
                    previewLoadingVoiceId = null,
                    onEnsureVoicesLoaded = { ensures++ },
                    onRetryLoadVoices = { retries++ },
                    onPreviewVoice = { previewed += it.id },
                    onStopPreview = { voiceEvents += "stop" },
                    onSelectVoice = {
                        voiceEvents += "select"
                        selected += it.id
                    },
                    onDismiss = { dismissed++ }
                )
            }
        }
    }

    @Test
    fun voicesList_searchesFiltersPreviewsAndSelects() {
        render(
            DataUiState.Success(
                listOf(
                    TestData.voice(id = "af_heart", name = "Heart", accent = "American", gender = "female"),
                    TestData.voice(id = "bm_george", name = "George", accent = "British", gender = "male")
                )
            )
        )

        assertEquals(1, ensures)
        compose.onNodeWithText("Studio Voices").assertIsDisplayed()

        compose.onNodeWithTag("voice_search_input").performTextInput("George")
        compose.onNodeWithTag("voice_card_bm_george").assertIsDisplayed()
        compose.onNodeWithTag("voice_card_af_heart").assertDoesNotExist()

        compose.onNodeWithTag("voice_gender_Male").performClick()
        compose.onNodeWithTag("voice_preview_btn_bm_george").performClick()
        assertEquals(listOf("bm_george"), previewed)

        compose.onNodeWithTag("voice_card_bm_george").performClick()
        assertEquals(listOf("bm_george"), selected)
    }

    @Test
    fun voiceSearch_withNoMatchesShowsEmptyMessage() {
        render(DataUiState.Success(listOf(TestData.voice())))

        compose.onNodeWithTag("voice_search_input").performTextInput("zzz")
        compose.onNodeWithText("No voices match that filter.").assertIsDisplayed()
    }

    @Test
    fun accentChips_filterTheList() {
        render(
            DataUiState.Success(
                listOf(
                    TestData.voice(id = "af_heart", name = "Heart", accent = "American"),
                    TestData.voice(id = "bf_emma", name = "Emma", accent = "British")
                )
            )
        )

        compose.onNodeWithTag("voice_accent_British").performClick()
        compose.onNodeWithTag("voice_card_bf_emma").assertIsDisplayed()
        compose.onNodeWithText("Emma").assertIsDisplayed()
    }

    @Test
    fun errorState_retriesLoadingVoices() {
        render(DataUiState.Error("Voices service is offline"))

        compose.onNodeWithText("Voices service is offline").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun selectingVoice_stopsPreviewFirst() {
        render(DataUiState.Success(listOf(TestData.voice())))

        compose.onNodeWithTag("voice_card_af_heart").performClick()
        assertEquals(listOf("stop", "select"), voiceEvents)
        assertEquals(listOf("af_heart"), selected)
        assertTrue(dismissed == 0)
    }
}
