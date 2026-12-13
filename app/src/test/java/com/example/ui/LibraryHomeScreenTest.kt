package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.data.model.AudioDocument
import com.example.ui.screens.LibraryHomeScreen
import com.example.ui.theme.CadenceTheme
import com.example.ui.viewmodel.ActionUiState
import com.example.ui.viewmodel.DataUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1800dp-xhdpi")
class LibraryHomeScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val openDocs = mutableListOf<AudioDocument>()
    private val deletedDocs = mutableListOf<AudioDocument>()
    private var importClicks = 0
    private var discoverClicks = 0
    private var profileClicks = 0
    private var refreshClicks = 0
    private var resumeClicks = 0
    private val playedRecs = mutableListOf<String>()

    private fun render(
        libraryState: DataUiState<List<AudioDocument>> = DataUiState.Success(
            listOf(
                TestData.document(id = "doc-1", title = "The Art of Stillness"),
                TestData.document(
                    id = "doc-2",
                    title = "Hollow Mountain",
                    author = "Ruth Way",
                    progressFraction = 0.0
                )
            )
        ),
        recommendations: List<com.example.data.model.AiRecommendation> = listOf(TestData.aiRecommendation()),
        aiRefreshState: ActionUiState = ActionUiState.Idle,
        offlineIds: Set<String> = setOf("doc-1"),
        playerState: com.example.ui.viewmodel.PlayerUiState = com.example.ui.viewmodel.PlayerUiState()
    ) {
        compose.setContent {
            CadenceTheme {
                val initialDocs = (libraryState as? DataUiState.Success)?.data.orEmpty()
                var docs by remember { mutableStateOf(initialDocs) }
                val effectiveState = if (libraryState is DataUiState.Success) {
                    DataUiState.Success(docs)
                } else {
                    libraryState
                }
                LibraryHomeScreen(
                    libraryState = effectiveState,
                    playerState = playerState,
                    aiRecommendations = recommendations,
                    aiRefreshState = aiRefreshState,
                    offlineDownloadedIds = offlineIds,
                    userPhotoUrl = null,
                    userDisplayName = "Guest Listener",
                    onOpenDocument = { openDocs += it },
                    onResumeActivePlayer = { resumeClicks++ },
                    onPlayAiRecommendation = { playedRecs += it.id },
                    onRefreshAiRecommendations = { refreshClicks++ },
                    onOpenImportSheet = { importClicks++ },
                    onOpenDiscover = { discoverClicks++ },
                    onOpenProfileSheet = { profileClicks++ },
                    onDeleteDocument = {
                        deletedDocs += it
                        docs = docs.filterNot { doc -> doc.id == it.id }
                    }
                )
            }
        }
    }

    @Test
    fun topBarAddSearchAndProfile_areInteractive() {
        render()

        compose.onNodeWithText("Cadence").assertIsDisplayed()
        compose.onNodeWithTag("top_import_button").performClick()
        compose.onNodeWithTag("profile_avatar_button").performClick()
        assertEquals(1, importClicks)
        assertEquals(1, profileClicks)

        compose.onNodeWithTag("search_text_field").assertDoesNotExist()
        compose.onNodeWithTag("top_search_toggle").performClick()
        compose.onNodeWithTag("search_text_field").assertIsDisplayed().performTextInput("art")
        compose.onNodeWithTag("library_card_doc-1").assertIsDisplayed()
        compose.onNodeWithTag("library_card_doc-2").assertDoesNotExist()

        compose.onNodeWithTag("top_search_toggle").performClick()
        compose.onNodeWithTag("search_text_field").assertDoesNotExist()
        compose.onNodeWithTag("library_card_doc-2").assertIsDisplayed()
    }

    @Test
    fun searchWithoutMatches_showsEditorialEmptyMessage() {
        render()

        compose.onNodeWithTag("top_search_toggle").performClick()
        compose.onNodeWithTag("search_text_field").performTextInput("zzzz")
        compose.onNodeWithText("No matches in your library").assertIsDisplayed()
    }

    @Test
    fun heroCarouselAndShelfView_supportOpenDeleteAndResume() {
        render()

        compose.onNodeWithTag("continue_listening_card").performClick()
        assertEquals("doc-1", openDocs.single().id)

        compose.onNodeWithTag("library_card_doc-2").performClick()
        assertEquals("doc-2", openDocs.last().id)

        compose.onNodeWithTag("library_see_all_button").performClick()
        compose.onAllNodesWithContentDescription("Remove from library")[0].performClick()
        assertEquals("doc-1", deletedDocs.single().id)
        compose.onAllNodesWithContentDescription("Remove from library").assertCountEquals(1)

        compose.onNodeWithTag("library_see_all_button").performClick()
        compose.onNodeWithTag("continue_listening_card").assertIsDisplayed()
    }

    @Test
    fun activePlayerHero_resumesAndOnlyTogglesPlayback() {
        val active = TestData.document(id = "doc-1")
        render(playerState = TestData.playerState(document = active))

        compose.onNodeWithText("NOW LISTENING").assertIsDisplayed()
        compose.onNodeWithTag("continue_listening_card").performClick()
        assertTrue(openDocs.isEmpty())
        assertEquals(1, resumeClicks)
    }

    @Test
    fun aiPicksRefreshPlayAndDiscoverGateway_work() {
        render()

        compose.onNodeWithTag("refresh_ai_picks_button").performClick()
        compose.onNodeWithTag("ai_rec_card_rec-1").performClick()
        assertEquals(1, refreshClicks)
        assertEquals(listOf("rec-1"), playedRecs)

        compose.onNodeWithTag("home_browse_discover_card").performClick()
        assertEquals(1, discoverClicks)
    }

    @Test
    fun aiPicksEmptyState_exposesCurateCallToAction() {
        render(recommendations = emptyList())

        compose.onNodeWithText("Personal Audio Picks").assertIsDisplayed()
        compose.onNodeWithTag("generate_ai_picks_cta").performClick()
        assertEquals(1, refreshClicks)
    }

    @Test
    fun aiPicksError_isRendered() {
        render(
            recommendations = emptyList(),
            aiRefreshState = ActionUiState.Error("Gemini is resting")
        )

        compose.onNodeWithText("Gemini is resting").assertIsDisplayed()
    }

    @Test
    fun emptyLibrary_invitesFirstImport() {
        render(libraryState = DataUiState.Success(emptyList()))

        compose.onNodeWithText("Your library is empty").assertIsDisplayed()
        compose.onNodeWithText("Add your first listen").performClick()
        assertEquals(1, importClicks)
    }

    @Test
    fun libraryError_isSurfaceToUser() {
        render(libraryState = DataUiState.Error("Could not reach your library"))

        compose.onNodeWithText("Could not reach your library").assertIsDisplayed()
    }

    @Test
    fun loadingLibrary_showsSkeletonWithoutCrashing() {
        render(libraryState = DataUiState.Loading)

        compose.onNodeWithTag("library_skeleton").assertIsDisplayed()
        compose.onNodeWithText("Library").assertIsDisplayed()
    }
}
