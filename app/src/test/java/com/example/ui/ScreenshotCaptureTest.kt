package com.example.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import com.example.ui.theme.CadenceTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotCaptureTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun saveView(name: String) {
        val view: View = compose.activity.window.decorView
        val metrics = compose.activity.resources.displayMetrics
        val w = if (view.width > 0) view.width else metrics.widthPixels
        val h = if (view.height > 0) view.height else metrics.heightPixels
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun saveWithDialog(name: String) {
        val view: View = compose.activity.window.decorView
        val metrics = compose.activity.resources.displayMetrics
        val w = if (view.width > 0) view.width else metrics.widthPixels
        val h = if (view.height > 0) view.height else metrics.heightPixels
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val dialogView = dialog?.takeIf { it.isShowing }?.window?.decorView
        if (dialogView != null) {
            dialogView.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            dialogView.layout(0, 0, w, h)
            dialogView.draw(canvas)
        }
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun launchGuestShell() {
        compose.setContent {
            CadenceTheme {
                AuthenticatedCadenceApp(user = null)
            }
        }
        compose.waitUntil(20_000) {
            compose.onAllNodesWithTag("continue_listening_card").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
    }

    @Test
    fun captureSheets() {
        launchGuestShell()
        compose.onNodeWithTag("top_import_button").performClick()
        compose.waitForIdle()
        saveWithDialog("11_import_sheet")

        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.waitForIdle()
        compose.onNodeWithTag("profile_avatar_button").performClick()
        compose.waitForIdle()
        saveWithDialog("12_profile_sheet")
    }

    @Test
    fun captureShellWalkthrough() {
        launchGuestShell()
        saveView("01_library")

        compose.onNodeWithTag("nav_tab_discover").performClick()
        compose.waitForIdle()
        saveView("02_discover")

        compose.onNodeWithTag("nav_tab_saved").performClick()
        compose.waitForIdle()
        saveView("03_saved")

        compose.onNodeWithTag("nav_tab_library").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("continue_listening_card").performClick()
        compose.waitForIdle()
        saveView("04_player")

        compose.onNodeWithTag("player_more_button").performClick()
        compose.waitForIdle()
        saveView("05_player_more")

        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.waitForIdle()

        compose.onNodeWithTag("profile_avatar_button").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("theme_mode_1").performClick()
        compose.waitForIdle()
        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.waitForIdle()
        saveView("06_library_dark")

        compose.onNodeWithTag("continue_listening_card").performClick()
        compose.waitForIdle()
        saveView("07_player_dark")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotStatesTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun saveView(name: String) {
        val view: android.view.View = compose.activity.window.decorView
        val metrics = compose.activity.resources.displayMetrics
        val w = if (view.width > 0) view.width else metrics.widthPixels
        val h = if (view.height > 0) view.height else metrics.heightPixels
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
        val bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun captureDiscoverLoaded() {
        compose.setContent {
            CadenceTheme {
                androidx.compose.material3.Surface(
                    modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.background
                ) {
                    com.example.ui.screens.DiscoverCatalogScreen(
                        pyBookWorksState = com.example.ui.viewmodel.DataUiState.Success(
                            listOf(
                                TestData.pyBookWork(id = "pb-1", title = "Meditations", author = "Marcus Aurelius"),
                                TestData.pyBookWork(id = "pb-2", title = "The Yellow Wallpaper", author = "Charlotte Perkins Gilman"),
                                TestData.pyBookWork(id = "pb-3", title = "The Metamorphosis", author = "Franz Kafka")
                            )
                        ),
                        pyBookCategories = listOf(TestData.pyBookCategory()),
                        wikipediaState = com.example.ui.viewmodel.DataUiState.Success(emptyList()),
                        rssState = com.example.ui.viewmodel.DataUiState.Success(emptyList()),
                        catalogActionState = com.example.ui.viewmodel.ActionUiState.Idle,
                        onEnsurePyBookLoaded = {},
                        onLoadPyBook = { _, _ -> },
                        onEnsureWikipediaLoaded = {},
                        onSearchWikipedia = {},
                        onEnsureRssLoaded = {},
                        onLoadRss = {},
                        onImportPyBookWork = { _, _, _ -> },
                        onImportWikipediaArticle = { _, _, _ -> },
                        onImportRssArticle = { _, _, _ -> },
                        onClearCatalogActionError = {}
                    )
                }
            }
        }
        saveView("08_discover_loaded")
    }

    @Test
    fun captureSavedPopulated() {
        val doc = TestData.document(id = "doc-1", title = "The Art of Stillness")
        compose.setContent {
            CadenceTheme {
                androidx.compose.material3.Surface(
                    modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.background
                ) {
                    com.example.ui.screens.SavedAndOfflineScreen(
                        offlineDownloads = listOf(TestData.offline(doc, sizeBytes = 3_400_000L)),
                        bookmarks = listOf(
                            TestData.bookmark(id = "bm-1", itemId = doc.id, itemTitle = doc.title),
                            TestData.bookmark(
                                id = "bm-2",
                                itemId = doc.id,
                                itemTitle = doc.title,
                                excerpt = "Attention is the rarest form of generosity.",
                                chapterTitle = "Chapter Two"
                            )
                        ),
                        libraryDocs = listOf(doc),
                        onPlayOfflineDocument = {},
                        onRemoveOfflineDownload = {},
                        onJumpToBookmark = { _, _, _ -> },
                        onDeleteBookmark = {}
                    )
                }
            }
        }
        saveView("09_saved_offline")
        compose.onNodeWithTag("saved_segment_1").performClick()
        compose.waitForIdle()
        saveView("10_saved_highlights")
    }
}
