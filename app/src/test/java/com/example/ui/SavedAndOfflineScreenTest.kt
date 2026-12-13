package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.local.OfflineDownloadInfo
import com.example.data.model.AudioBookmark
import com.example.data.model.AudioDocument
import com.example.ui.screens.SavedAndOfflineScreen
import com.example.ui.theme.CadenceTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1600dp-xhdpi")
class SavedAndOfflineScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val played = mutableListOf<AudioDocument>()
    private val removed = mutableListOf<AudioDocument>()
    private val jumps = mutableListOf<Triple<String, Int, Int>>()
    private val deletedBookmarks = mutableListOf<String>()
    private var discoverClicks = 0
    private var importClicks = 0

    private fun render(
        offline: List<OfflineDownloadInfo> = emptyList(),
        bookmarks: List<AudioBookmark> = emptyList(),
        library: List<AudioDocument> = listOf(TestData.document())
    ) {
        compose.setContent {
            CadenceTheme {
                SavedAndOfflineScreen(
                    offlineDownloads = offline,
                    bookmarks = bookmarks,
                    libraryDocs = library,
                    onPlayOfflineDocument = { played += it },
                    onRemoveOfflineDownload = { removed += it },
                    onJumpToBookmark = { doc, ch, se -> jumps += Triple(doc.id, ch, se) },
                    onDeleteBookmark = { deletedBookmarks += it },
                    onOpenDiscover = { discoverClicks++ },
                    onOpenImport = { importClicks++ }
                )
            }
        }
    }

    @Test
    fun emptyOfflineAndHighlights_haveEditorialEmptyStates() {
        render()

        compose.onNodeWithText("No offline downloads yet").assertIsDisplayed()
        compose.onNodeWithText("Browse free books").assertIsDisplayed().performClick()
        compose.onNodeWithText("Add a document").assertIsDisplayed().performClick()
        assertEquals(1, discoverClicks)
        assertEquals(1, importClicks)

        compose.onNodeWithTag("saved_segment_1").performClick()
        compose.onNodeWithText("No saved passages yet").assertIsDisplayed()
        compose.onNodeWithText("Browse free books").assertIsDisplayed().performClick()
        compose.onNodeWithText("Add a document").assertIsDisplayed().performClick()
        assertEquals(2, discoverClicks)
        assertEquals(2, importClicks)
    }

    @Test
    fun offlineList_playsAndRemovesItems() {
        render(offline = listOf(TestData.offline()))

        compose.onNodeWithText("2.3 MB saved on device").assertIsDisplayed()
        compose.onNodeWithTag("offline_item_doc-1").performClick()
        compose.onNodeWithTag("remove_offline_doc-1").performClick()

        assertEquals("doc-1", played.single().id)
        assertEquals("doc-1", removed.single().id)
    }

    @Test
    fun highlightsList_jumpsAndDeletes() {
        render(
            bookmarks = listOf(TestData.bookmark()),
            offline = listOf(TestData.offline())
        )

        compose.onNodeWithTag("saved_segment_1").performClick()
        compose.onNodeWithText("“Stillness is the pause between the notes.”").assertIsDisplayed()
        compose.onNodeWithTag("bookmark_card_bm-1").performClick()
        assertEquals(Triple("doc-1", 0, 0), jumps.single())

        compose.onAllNodesWithContentDescription("Delete highlight")[0].performClick()
        assertEquals(listOf("bm-1"), deletedBookmarks)
    }


    @Test
    fun highlightWithoutLinkedDocument_cannotJump() {
        render(
            bookmarks = listOf(TestData.bookmark(itemId = "missing-doc")),
            library = emptyList()
        )

        compose.onNodeWithTag("saved_segment_1").performClick()
        compose.onNodeWithTag("bookmark_card_bm-1").performClick()
        compose.onNodeWithText("Play from here").assertDoesNotExist()
        assertTrue(jumps.isEmpty())
    }

    @Test
    fun offlineSegmentCountsUpdateTheHeaderSummary() {
        render(
            offline = listOf(
                TestData.offline(TestData.document(id = "doc-1")),
                TestData.offline(TestData.document(id = "doc-2", title = "Hollow Mountain"), 800_000L)
            )
        )

        compose.onNodeWithText("3.1 MB saved on device").assertIsDisplayed()
        compose.onNodeWithTag("saved_segment_1").performClick()
        compose.onNodeWithText("2 offline · 0 highlights").assertIsDisplayed()
    }
}
