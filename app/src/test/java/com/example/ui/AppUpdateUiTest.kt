package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.update.AppUpdateInstallState
import com.example.ui.components.AppUpdateBanner
import com.example.ui.components.AppUpdateBottomSheet
import com.example.ui.theme.CadenceTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1600dp-xhdpi")
class AppUpdateUiTest {

    @get:Rule
    val compose = createComposeRule()

    private var bannerOpens = 0
    private var bannerDismisses = 0
    private var installs = 0
    private var sheetDismisses = 0

    @Test
    fun banner_showsVersionAndSupportsOpenAndDismiss() {
        compose.setContent {
            CadenceTheme {
                AppUpdateBanner(
                    info = TestData.updateInfo(versionName = "1.4.0"),
                    onOpenUpdateSheet = { bannerOpens++ },
                    onDismiss = { bannerDismisses++ }
                )
            }
        }

        compose.onNodeWithText("Cadence 1.4.0 is ready").assertIsDisplayed()
        compose.onNodeWithText("Safe upgrade · Library & progress kept").assertIsDisplayed()
        compose.onNodeWithTag("app_update_banner_cta").performClick()
        compose.onNodeWithTag("app_update_banner_dismiss").performClick()

        assertEquals(1, bannerOpens)
        assertEquals(1, bannerDismisses)
    }

    @Test
    fun bottomSheet_showsReleaseNotesAndInstallsOrDefers() {
        compose.setContent {
            CadenceTheme {
                AppUpdateBottomSheet(
                    info = TestData.updateInfo(versionName = "1.4.0"),
                    currentVersionLabel = "v1.3.0 (8)",
                    onInstallUpdate = { installs++ },
                    onDismiss = { sheetDismisses++ }
                )
            }
        }

        compose.onNodeWithText("New Update Ready").assertIsDisplayed()
        compose.onNodeWithText("Version 1.4.0 · Build 9 (installed: v1.3.0 (8))").assertIsDisplayed()
        compose.onNodeWithText("Faster chapter imports and a calmer player.").assertIsDisplayed()
        compose.onNodeWithTag("app_update_install_button").performClick()
        compose.onNodeWithTag("app_update_later_button").performClick()

        assertEquals(1, installs)
        assertEquals(1, sheetDismisses)
    }

    @Test
    fun bottomSheet_showsDownloadProgressAndAllowsCancellation() {
        var cancelled = 0
        val info = TestData.updateInfo(versionName = "1.4.0")
        compose.setContent {
            CadenceTheme {
                AppUpdateBottomSheet(
                    info = info,
                    currentVersionLabel = "v1.3.0 (8)",
                    onInstallUpdate = {},
                    onDismiss = {},
                    installState = AppUpdateInstallState.Downloading(
                        info = info,
                        progressPercent = 42,
                        bytesDownloaded = 50L,
                        totalBytes = 100L
                    ),
                    onCancelDownload = { cancelled++ }
                )
            }
        }

        compose.onNodeWithText("Downloading Cadence…").assertIsDisplayed()
        compose.onNodeWithText("42%").assertIsDisplayed()
        compose.onNodeWithTag("update_cancel_download_button").performClick()
        assertEquals(1, cancelled)
    }

    @Test
    fun bottomSheet_guidesUserThroughInstallPermission() {
        var openedSettings = 0
        val info = TestData.updateInfo()
        compose.setContent {
            CadenceTheme {
                AppUpdateBottomSheet(
                    info = info,
                    currentVersionLabel = "v1.0.0 (1)",
                    onInstallUpdate = {},
                    onDismiss = {},
                    installState = AppUpdateInstallState.NeedsInstallPermission(
                        info = info,
                        apkFile = java.io.File("cadence-update.apk")
                    ),
                    onOpenInstallPermissionSettings = { openedSettings++ }
                )
            }
        }

        compose.onNodeWithText("Allow from this source", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Allow and continue").performClick()
        assertEquals(1, openedSettings)
    }

    @Test
    fun bottomSheet_dataSafetyAssuranceIsVisible() {
        compose.setContent {
            CadenceTheme {
                AppUpdateBottomSheet(
                    info = TestData.updateInfo(),
                    currentVersionLabel = "v1.0.0 (1)",
                    onInstallUpdate = {},
                    onDismiss = {}
                )
            }
        }

        compose.onNodeWithText(
            "Your library, listening progress, bookmarks, and voice settings are preserved when updating."
        ).assertIsDisplayed()
    }
    @Test
    fun bottomSheet_unknownDownloadSizeHidesZeroPercent() {
        val info = TestData.updateInfo()
        compose.setContent {
            CadenceTheme {
                AppUpdateBottomSheet(
                    info = info,
                    currentVersionLabel = "v1.3.0 (8)",
                    onInstallUpdate = {},
                    onDismiss = {},
                    installState = AppUpdateInstallState.Downloading(
                        info = info,
                        progressPercent = 0,
                        bytesDownloaded = 512L,
                        totalBytes = 0L
                    )
                )
            }
        }

        compose.onNodeWithText("512 B").assertIsDisplayed()
        compose.onNodeWithText("0%").assertDoesNotExist()
    }

    @Test
    fun bottomSheet_signatureConflictDoesNotOfferRetry() {
        var retries = 0
        var openedRelease = 0
        val info = TestData.updateInfo()
        compose.setContent {
            CadenceTheme {
                AppUpdateBottomSheet(
                    info = info,
                    currentVersionLabel = "v1.3.0 (8)",
                    onInstallUpdate = { retries++ },
                    onDismiss = {},
                    onOpenReleasePage = { openedRelease++ },
                    installState = AppUpdateInstallState.Failed(
                        info = info,
                        message = "Signing key mismatch",
                        isSignatureConflict = true
                    )
                )
            }
        }

        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.onNodeWithTag("update_retry_button").performClick()
        assertEquals(0, retries)
        assertEquals(1, openedRelease)
    }

    @Test
    fun bottomSheet_ignoresInstallerStateFromOlderReleases() {
        val oldInfo = TestData.updateInfo(versionCode = 9, versionName = "1.4.0")
        val newInfo = TestData.updateInfo(versionCode = 10, versionName = "1.5.0")
        var installs = 0
        compose.setContent {
            CadenceTheme {
                AppUpdateBottomSheet(
                    info = newInfo,
                    currentVersionLabel = "v1.3.0 (8)",
                    onInstallUpdate = { installs++ },
                    onDismiss = {},
                    installState = AppUpdateInstallState.Completed(oldInfo)
                )
            }
        }

        compose.onNodeWithTag("app_update_install_button").performClick()
        assertEquals(1, installs)
    }
}
