package com.example.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.data.catalog.RssFeedItem
import com.example.data.catalog.WikipediaArticleItem
import com.example.data.pybook.PyBookCategory
import com.example.data.pybook.PyBookWork
import com.example.ui.screens.DiscoverCatalogScreen
import com.example.ui.theme.CadenceTheme
import com.example.ui.viewmodel.ActionUiState
import com.example.ui.viewmodel.DataUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1800dp-xhdpi")
class DiscoverCatalogScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private var ensureBooks = 0
    private var ensureWiki = 0
    private var ensureRss = 0
    private val bookLoads = mutableListOf<Pair<String, String>>()
    private val wikiSearches = mutableListOf<String>()
    private val rssLoads = mutableListOf<String>()
    private data class CatalogImport(val kind: String, val asBrief: Boolean)
    private val imports = mutableListOf<CatalogImport>()

    private fun render(
        works: DataUiState<List<PyBookWork>> = DataUiState.Success(listOf(TestData.pyBookWork())),
        categories: List<PyBookCategory> = listOf(TestData.pyBookCategory()),
        wikipedia: DataUiState<List<WikipediaArticleItem>> = DataUiState.Success(listOf(TestData.wikipediaArticle())),
        rss: DataUiState<List<RssFeedItem>> = DataUiState.Success(listOf(TestData.rssItem())),
        catalogAction: ActionUiState = ActionUiState.Idle,
        catalogActionState: MutableState<ActionUiState>? = null
    ) {
        compose.setContent {
            CadenceTheme {
                DiscoverCatalogScreen(
                    pyBookWorksState = works,
                    pyBookCategories = categories,
                    wikipediaState = wikipedia,
                    rssState = rss,
                    catalogActionState = catalogActionState?.value ?: catalogAction,
                    onEnsurePyBookLoaded = { ensureBooks++ },
                    onLoadPyBook = { q, c -> bookLoads += q to c },
                    onEnsureWikipediaLoaded = { ensureWiki++ },
                    onSearchWikipedia = { wikiSearches += it },
                    onEnsureRssLoaded = { ensureRss++ },
                    onLoadRss = { rssLoads += it },
                    onImportPyBookWork = { _, brief, _ -> imports += CatalogImport("work", brief) },
                    onImportWikipediaArticle = { _, brief, _ -> imports += CatalogImport("wiki", brief) },
                    onImportRssArticle = { _, brief, _ -> imports += CatalogImport("rss", brief) },
                    onClearCatalogActionError = {
                        catalogActionState?.value = ActionUiState.Idle
                    }
                )
            }
        }
    }

    @Test
    fun booksChannel_loadsSearchesFiltersAndImports() {
        render()

        assertEquals(1, ensureBooks)
        compose.onNodeWithTag("pybook_search_input").performTextInput("meditations")
        compose.onNodeWithTag("pybook_search_submit").performClick()
        assertEquals("meditations" to "all", bookLoads.last())

        compose.onNodeWithTag("pybook_cat_fiction").performClick()
        assertEquals("fiction", bookLoads.last().second)

        compose.onNodeWithTag("pybook_work_pb-1").performClick()
        compose.onNodeWithText("Listen Full Edition").assertIsDisplayed()
        compose.onNodeWithTag("discover_listen_full_cta").performClick()
        assertEquals(CatalogImport("work", false), imports.single())

        compose.onNodeWithTag("discover_ai_brief_cta").performClick()
        assertEquals(CatalogImport("work", true), imports.last())
    }

    @Test
    fun booksChannel_errorStateRetries() {
        render(works = DataUiState.Error("Catalog offline"))

        compose.onNodeWithText("Catalog offline").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, bookLoads.size)
    }

    @Test
    fun booksChannel_emptyStateExplainsHowToRecover() {
        render(works = DataUiState.Success(emptyList()))

        compose.onNodeWithText("No books found").assertIsDisplayed()
    }

    @Test
    fun deepDivesChannel_searchesChipsAndImportsBothFormats() {
        render()

        compose.onNodeWithTag("discover_channel_1").performClick()
        compose.waitUntil(5_000) { ensureWiki == 1 }

        compose.onNodeWithTag("wiki_chip_Stoicism").performClick()
        assertEquals(listOf("Stoicism"), wikiSearches)

        compose.onNodeWithTag("wiki_search_input").performTextInput("Ada Lovelace")
        compose.onNodeWithTag("wiki_search_submit").performClick()
        assertEquals("Ada Lovelace", wikiSearches.last())

        compose.onNodeWithTag("wiki_article_101").performClick()
        compose.onNodeWithTag("discover_listen_full_cta").performClick()
        assertEquals(CatalogImport("wiki", false), imports.single())
        compose.onNodeWithTag("discover_ai_brief_cta").performClick()
        assertEquals(CatalogImport("wiki", true), imports.last())
    }

    @Test
    fun deepDives_errorAndEmptyStates() {
        render(wikipedia = DataUiState.Error("Wikipedia unreachable"))

        compose.onNodeWithTag("discover_channel_1").performClick()
        compose.onNodeWithText("Wikipedia unreachable").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf("Stoicism"), wikiSearches)
    }

    @Test
    fun deepDives_emptyStateExplainsHowToRecover() {
        render(wikipedia = DataUiState.Success(emptyList()))

        compose.onNodeWithTag("discover_channel_1").performClick()
        compose.onNodeWithText("No deep dives found").assertIsDisplayed()
    }

    @Test
    fun feedsChannel_loadsCategoriesRefreshesAndImports() {
        render()

        compose.onNodeWithTag("discover_channel_2").performClick()
        compose.waitUntil(5_000) { ensureRss == 1 }

        compose.onNodeWithTag("rss_cat_Tech").performClick()
        assertEquals("Tech", rssLoads.last())

        compose.onNodeWithTag("rss_refresh_button").performClick()
        assertEquals("Tech", rssLoads.last())

        compose.onNodeWithTag("rss_item_rss-1").performClick()
        compose.onNodeWithTag("discover_listen_full_cta").performClick()
        assertEquals(CatalogImport("rss", false), imports.single())
        compose.onNodeWithTag("discover_ai_brief_cta").performClick()
        assertEquals(CatalogImport("rss", true), imports.last())
    }

    @Test
    fun feedsChannel_errorStateRetries() {
        render(rss = DataUiState.Error("Feeds offline"))

        compose.onNodeWithTag("discover_channel_2").performClick()
        compose.onNodeWithText("Feeds offline").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertFalse(rssLoads.isEmpty())
    }


    @Test
    fun previewSheet_surfacesImportErrors() {
        val actionState = mutableStateOf<ActionUiState>(ActionUiState.Idle)
        render(catalogActionState = actionState)

        compose.onNodeWithTag("pybook_work_pb-1").performClick()
        actionState.value = ActionUiState.Error("This edition could not be extracted")
        compose.waitForIdle()
        compose.onNodeWithText("This edition could not be extracted").assertIsDisplayed()
        compose.onNodeWithTag("discover_ai_brief_cta").performClick()
        assertEquals(CatalogImport("work", true), imports.single())
    }

    @Test
    fun previewSheet_showsBusyThenErrorFeedback() {
        val actionState = mutableStateOf<ActionUiState>(ActionUiState.Idle)
        render(catalogActionState = actionState)

        compose.onNodeWithTag("pybook_work_pb-1").performClick()
        actionState.value = ActionUiState.Loading("Preparing chapters from Project Gutenberg…")
        compose.waitForIdle()
        compose.onNodeWithText("Preparing chapters from Project Gutenberg…").assertIsDisplayed()
        assertTrue(imports.isEmpty())

        actionState.value = ActionUiState.Error("This edition could not be extracted")
        compose.waitForIdle()
        compose.onNodeWithText("This edition could not be extracted").assertIsDisplayed()
    }
}
