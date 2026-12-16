package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.local.LocalGuestRepository
import com.example.data.update.AppUpdateInfo
import com.example.data.update.AppUpdateInstallState
import com.example.data.update.UpdateCheckState
import com.example.firebase.onGoogleSignInClicked
import com.example.firebase.signOutUser
import com.example.ui.components.AppUpdateBanner
import com.example.ui.components.AppUpdateBottomSheet
import com.example.ui.components.FloatingMiniPlayer
import com.example.ui.screens.DiscoverCatalogScreen
import com.example.ui.screens.ImportContentBottomSheet
import com.example.ui.screens.LibraryHomeScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.ProfileAndThemeBottomSheet
import com.example.ui.screens.SavedAndOfflineScreen
import com.example.ui.screens.VoicePickerBottomSheet
import com.example.ui.theme.CadenceTheme
import com.example.ui.viewmodel.ActionUiState
import com.example.ui.viewmodel.CadenceViewModel
import com.example.ui.viewmodel.DataUiState
import com.example.ui.viewmodel.PendingSharePayload
import com.google.firebase.auth.FirebaseUser

private data class NavTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun AuthenticatedCadenceApp(
    user: FirebaseUser?,
    pendingSharePayload: PendingSharePayload? = null,
    onConsumeSharePayload: () -> Unit = {},
    openUpdateRequest: Boolean = false,
    onConsumeOpenUpdate: () -> Unit = {},
    onGuestSignedIn: () -> Unit = {},
    onSignedOut: () -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val isGuestMode = user == null
    val uid = user?.uid ?: LocalGuestRepository.GUEST_USER_ID
    val displayName = user?.displayName?.takeIf { it.isNotBlank() }
        ?: user?.email?.substringBefore("@")
        ?: "Guest Listener"
    val photoUrl = user?.photoUrl?.toString()

    val viewModel: CadenceViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                CadenceViewModel(
                    appContext = appContext,
                    userId = uid,
                    userDisplayName = displayName,
                    isGuestMode = isGuestMode
                )
            }
        }
    )

    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val aiRecommendations by viewModel.aiRecommendations.collectAsStateWithLifecycle()
    val aiRefreshState by viewModel.aiRefreshState.collectAsStateWithLifecycle()
    val offlineDownloads by viewModel.offlineDownloads.collectAsStateWithLifecycle()
    val offlineDownloadedIds by viewModel.offlineDownloadedIds.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val pyBookWorksState by viewModel.pyBookWorksState.collectAsStateWithLifecycle()
    val pyBookCategories by viewModel.pyBookCategories.collectAsStateWithLifecycle()
    val voicesState by viewModel.voicesState.collectAsStateWithLifecycle()
    val previewingVoiceId by viewModel.previewingVoiceId.collectAsStateWithLifecycle()
    val previewLoadingVoiceId by viewModel.previewLoadingVoiceId.collectAsStateWithLifecycle()
    val wikipediaState by viewModel.wikipediaState.collectAsStateWithLifecycle()
    val rssState by viewModel.rssFeedsState.collectAsStateWithLifecycle()
    val catalogActionState by viewModel.catalogActionState.collectAsStateWithLifecycle()
    val aiBriefState by viewModel.aiBriefState.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val updateInstallState by viewModel.updateInstallState.collectAsStateWithLifecycle()
    val updateNotificationsEnabled by viewModel.updateNotificationsEnabled.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable(uid) { mutableIntStateOf(0) } // 0=Library, 1=Discover, 2=Saved
    var isPlayerFullScreen by rememberSaveable(uid) { mutableStateOf(false) }
    var showImportSheet by remember { mutableStateOf(false) }
    var showProfileSheet by remember { mutableStateOf(false) }
    var showVoicePickerSheet by remember { mutableStateOf(false) }
    var showUpdateSheet by remember { mutableStateOf(false) }
    var autoOpenedInstallVersion by rememberSaveable(uid) { mutableStateOf<String?>(null) }
    var dismissedInstallerBannerVersion by rememberSaveable(uid) { mutableStateOf<String?>(null) }
    var isUpgradingGuestAuth by remember { mutableStateOf(false) }
    var guestSignInError by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setUpdateNotificationsEnabled(true)
        if (!granted) {
            viewModel.showToast("In-app update banners remain active even with system notifications off")
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeToast()
        }
    }

    val availableUpdate = updateState as? UpdateCheckState.UpdateAvailable
    val rawInstallInfo: AppUpdateInfo? = when (val state = updateInstallState) {
        is AppUpdateInstallState.Downloading -> state.info
        is AppUpdateInstallState.Verifying -> state.info
        is AppUpdateInstallState.NeedsInstallPermission -> state.info
        is AppUpdateInstallState.Installing -> state.info
        is AppUpdateInstallState.WaitingUserConfirmation -> state.info
        is AppUpdateInstallState.Completed -> state.info
        is AppUpdateInstallState.Failed -> state.info
        AppUpdateInstallState.Idle -> null
    }
    val displayUpdateInfo = when (updateInstallState) {
        AppUpdateInstallState.Idle,
        is AppUpdateInstallState.Completed -> availableUpdate?.info ?: rawInstallInfo
        else -> rawInstallInfo ?: availableUpdate?.info
    }
    val effectiveInstallState = if (
        rawInstallInfo != null &&
        displayUpdateInfo != null &&
        rawInstallInfo.versionKey == displayUpdateInfo.versionKey
    ) {
        updateInstallState
    } else {
        AppUpdateInstallState.Idle
    }
    val installInfo: AppUpdateInfo? = when (effectiveInstallState) {
        AppUpdateInstallState.Idle -> null
        else -> rawInstallInfo
    }

    LaunchedEffect(openUpdateRequest, displayUpdateInfo, updateState) {
        if (!openUpdateRequest) return@LaunchedEffect
        when {
            displayUpdateInfo != null -> {
                showUpdateSheet = true
                onConsumeOpenUpdate()
            }
            updateState == UpdateCheckState.Idle -> {
                viewModel.checkForAppUpdates(manual = true)
            }
            updateState !is UpdateCheckState.Checking -> {
                onConsumeOpenUpdate()
            }
        }
    }

    // Present release notes once per published version, then let the banner remain unobtrusive.
    LaunchedEffect(updateState) {
        val available = updateState as? UpdateCheckState.UpdateAvailable
            ?: return@LaunchedEffect
        if (!viewModel.hasShownUpdateDetails(available.info)) {
            viewModel.markUpdateDetailsShown(available.info)
            showUpdateSheet = true
        }
    }

    // A DownloadManager task survives process death. Re-open its controls once after Cadence
    // recreates its UI so users can see progress or continue the permission/install step.
    LaunchedEffect(updateInstallState) {
        val info = installInfo ?: return@LaunchedEffect
        if (autoOpenedInstallVersion != info.versionKey) {
            autoOpenedInstallVersion = info.versionKey
            showUpdateSheet = true
        }
    }

    LaunchedEffect(pendingSharePayload) {
        val payload = pendingSharePayload ?: return@LaunchedEffect
        onConsumeSharePayload()
        viewModel.handleSharedPayload(payload) { doc ->
            viewModel.openDocument(doc, autoPlay = true)
            isPlayerFullScreen = true
        }
    }

    if (selectedTab != 0 && !isPlayerFullScreen) {
        BackHandler { selectedTab = 0 }
    }

    // Jakob's Law: canonical 3-tab order (Home Library -> Discover -> Saved)
    val navTabs = remember {
        listOf(
            NavTab("Library", Icons.Filled.Home, Icons.Outlined.Home, "nav_tab_library"),
            NavTab("Discover", Icons.Outlined.Explore, Icons.Outlined.Explore, "nav_tab_discover"),
            NavTab("Saved", Icons.Filled.Bookmark, Icons.Outlined.BookmarkBorder, "nav_tab_saved")
        )
    }

    CadenceTheme(themeMode = themeMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 700.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = {
                    SnackbarHost(snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            shape = RoundedCornerShape(16.dp),
                            containerColor = MaterialTheme.colorScheme.onBackground,
                            contentColor = MaterialTheme.colorScheme.background,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                },
                bottomBar = {
                    if (!useNavigationRail && !isPlayerFullScreen) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AnimatedVisibility(
                                visible = playerState.document != null,
                                enter = slideInVertically { it } + fadeIn(),
                                exit = slideOutVertically { it } + fadeOut()
                            ) {
                                FloatingMiniPlayer(
                                    playerState = playerState,
                                    onOpenPlayer = { isPlayerFullScreen = true },
                                    onTogglePlayPause = { viewModel.togglePlayPause() }
                                )
                            }
                            HorizontalDivider(
                                thickness = 0.75.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.background,
                                tonalElevation = 0.dp,
                                windowInsets = WindowInsets.navigationBars
                            ) {
                                navTabs.forEachIndexed { idx, tab ->
                                    val selected = selectedTab == idx
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { selectedTab = idx },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = tab.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.onBackground,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                        ),
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail && !isPlayerFullScreen) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.background,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            navTabs.forEachIndexed { idx, tab ->
                                val selected = selectedTab == idx
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { selectedTab = idx },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 760.dp)
                        ) {
                            // Background Share-to-Cadence import progress banner
                            val bgImport = importState
                            if (!showImportSheet && bgImport is ActionUiState.Loading) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            text = bgImport.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }

                            // A single update surface covers both newly available releases and
                            // recovered in-progress installer tasks.
                            val activeInstallerState = effectiveInstallState !is AppUpdateInstallState.Idle
                            val showAvailableBanner = availableUpdate != null &&
                                !availableUpdate.bannerDismissed
                            val showInstallerBanner = installInfo != null &&
                                activeInstallerState &&
                                dismissedInstallerBannerVersion != installInfo.versionKey
                            val bannerInfo = displayUpdateInfo
                            AnimatedVisibility(
                                visible = bannerInfo != null &&
                                    (showAvailableBanner || showInstallerBanner)
                            ) {
                                if (bannerInfo != null) {
                                    val (headline, statusText, ctaText) = when (val state = effectiveInstallState) {
                                        is AppUpdateInstallState.Downloading -> Triple(
                                            "Updating Cadence",
                                            if (state.isPaused) "Waiting for Android to resume…" else "Downloading · ${state.progressPercent}%",
                                            "Continue"
                                        )
                                        is AppUpdateInstallState.Verifying -> Triple(
                                            "Checking update",
                                            "Verifying the downloaded APK…",
                                            "Continue"
                                        )
                                        is AppUpdateInstallState.NeedsInstallPermission -> Triple(
                                            "One more step",
                                            "Allow installation permission to continue",
                                            "Continue"
                                        )
                                        is AppUpdateInstallState.Installing -> Triple(
                                            "Installing Cadence",
                                            "Preparing Android installer…",
                                            "Continue"
                                        )
                                        is AppUpdateInstallState.WaitingUserConfirmation -> Triple(
                                            "Confirm update",
                                            "Finish in Android's installer",
                                            "Continue"
                                        )
                                        is AppUpdateInstallState.Completed -> Triple(
                                            "Cadence is updated",
                                            "Version ${state.info.versionName} is installed",
                                            "Details"
                                        )
                                        is AppUpdateInstallState.Failed -> Triple(
                                            "Update needs attention",
                                            "Tap to review the problem",
                                            "Review"
                                        )
                                        AppUpdateInstallState.Idle -> Triple(
                                            null,
                                            "Safe upgrade · Library & progress kept",
                                            "Update"
                                        )
                                    }
                                    AppUpdateBanner(
                                        info = bannerInfo,
                                        headline = headline,
                                        statusText = statusText,
                                        ctaText = ctaText,
                                        canDismiss = true,
                                        onOpenUpdateSheet = {
                                            viewModel.markUpdateDetailsShown(bannerInfo)
                                            showUpdateSheet = true
                                        },
                                        onDismiss = {
                                            if (installInfo != null && activeInstallerState) {
                                                dismissedInstallerBannerVersion = installInfo.versionKey
                                            }
                                            viewModel.dismissUpdateBanner()
                                        }
                                    )
                                }
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                when (selectedTab) {
                                    0 -> LibraryHomeScreen(
                                        libraryState = libraryState,
                                        playerState = playerState,
                                        aiRecommendations = aiRecommendations,
                                        aiRefreshState = aiRefreshState,
                                        offlineDownloadedIds = offlineDownloadedIds,
                                        userPhotoUrl = photoUrl,
                                        userDisplayName = displayName,
                                        onOpenDocument = { doc ->
                                            viewModel.openDocument(doc, autoPlay = true)
                                            isPlayerFullScreen = true
                                        },
                                        onResumeActivePlayer = {
                                            isPlayerFullScreen = true
                                            if (!playerState.isPlaying) {
                                                viewModel.togglePlayPause()
                                            }
                                        },
                                        onPlayAiRecommendation = { rec ->
                                            viewModel.saveAndPlayAiRecommendation(rec) { doc ->
                                                viewModel.openDocument(doc, autoPlay = true)
                                                isPlayerFullScreen = true
                                            }
                                        },
                                        onRefreshAiRecommendations = { viewModel.refreshAiRecommendations() },
                                        onOpenImportSheet = { showImportSheet = true },
                                        onOpenDiscover = { selectedTab = 1 },
                                        onOpenProfileSheet = { showProfileSheet = true },
                                        onDeleteDocument = { doc -> viewModel.deleteLibraryItem(doc) }
                                    )

                                    1 -> DiscoverCatalogScreen(
                                        pyBookWorksState = pyBookWorksState,
                                        pyBookCategories = pyBookCategories,
                                        wikipediaState = wikipediaState,
                                        rssState = rssState,
                                        catalogActionState = catalogActionState,
                                        onEnsurePyBookLoaded = { viewModel.ensurePyBookLoaded() },
                                        onLoadPyBook = { q, catId -> viewModel.loadPyBookWorks(q, catId) },
                                        onEnsureWikipediaLoaded = { viewModel.ensureWikipediaLoaded() },
                                        onSearchWikipedia = { q -> viewModel.searchWikipedia(q) },
                                        onEnsureRssLoaded = { viewModel.ensureRssLoaded() },
                                        onLoadRss = { cat -> viewModel.loadRssFeeds(cat) },
                                        onImportPyBookWork = { work, asBrief, onDone ->
                                            viewModel.importPyBookWork(work, asBrief) { doc ->
                                                onDone()
                                                viewModel.openDocument(doc, autoPlay = true)
                                                isPlayerFullScreen = true
                                            }
                                        },
                                        onImportWikipediaArticle = { article, asBrief, onDone ->
                                            viewModel.importWikipediaArticle(article, asBrief) { doc ->
                                                onDone()
                                                viewModel.openDocument(doc, autoPlay = true)
                                                isPlayerFullScreen = true
                                            }
                                        },
                                        onImportRssArticle = { item, asBrief, onDone ->
                                            viewModel.importRssArticle(item, asBrief) { doc ->
                                                onDone()
                                                viewModel.openDocument(doc, autoPlay = true)
                                                isPlayerFullScreen = true
                                            }
                                        },
                                        onClearCatalogActionError = { viewModel.clearCatalogActionError() }
                                    )

                                    2 -> SavedAndOfflineScreen(
                                        offlineDownloads = offlineDownloads,
                                        bookmarks = bookmarks,
                                        libraryDocs = (libraryState as? DataUiState.Success)?.data.orEmpty(),
                                        onPlayOfflineDocument = { doc ->
                                            viewModel.openDocument(doc, autoPlay = true)
                                            isPlayerFullScreen = true
                                        },
                                        onRemoveOfflineDownload = { doc -> viewModel.toggleOfflineDownload(doc) },
                                        onJumpToBookmark = { doc, chapIdx, sentIdx ->
                                            viewModel.openDocument(
                                                document = doc,
                                                chapterIndex = chapIdx,
                                                sentenceIndex = sentIdx,
                                                autoPlay = true
                                            )
                                            isPlayerFullScreen = true
                                        },
                                        onDeleteBookmark = { id -> viewModel.deleteBookmark(id) },
                                        onOpenDiscover = { selectedTab = 1 },
                                        onOpenImport = { showImportSheet = true }
                                    )
                                }
                            }

                            if (useNavigationRail && !isPlayerFullScreen && playerState.document != null) {
                                FloatingMiniPlayer(
                                    playerState = playerState,
                                    onOpenPlayer = { isPlayerFullScreen = true },
                                    onTogglePlayPause = { viewModel.togglePlayPause() }
                                )
                            }
                        }
                    }
                }
            }

            // --- FULL-SCREEN IMMERSIVE NOW PLAYING OVERLAY ---
            AnimatedVisibility(
                visible = isPlayerFullScreen && playerState.document != null,
                enter = slideInVertically(
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    initialOffsetY = { it }
                ),
                exit = slideOutVertically(
                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                    targetOffsetY = { it }
                )
            ) {
                val activeDoc = playerState.document
                if (activeDoc != null) {
                    NowPlayingScreen(
                        playerState = playerState,
                        bookmarks = bookmarks,
                        isOfflineDownloaded = offlineDownloadedIds.contains(activeDoc.id),
                        aiBriefState = aiBriefState,
                        onNavigateBack = { isPlayerFullScreen = false },
                        onTogglePlayPause = { viewModel.togglePlayPause() },
                        onSeekSentence = { idx -> viewModel.seekToSentence(idx) },
                        onSeekFraction = { frac -> viewModel.seekByFraction(frac) },
                        onSkipChapter = { delta -> viewModel.skipChapter(delta) },
                        onJumpChapter = { ch -> viewModel.jumpToChapter(ch) },
                        onChangeSpeed = { spd -> viewModel.setPlaybackSpeed(spd) },
                        onSelectSleepTimer = { opt -> viewModel.setSleepTimer(opt) },
                        onToggleBookmark = { viewModel.toggleCurrentSentenceBookmark() },
                        onToggleOfflineDownload = { viewModel.toggleOfflineDownload(activeDoc) },
                        onToggleLyricsMode = { viewModel.toggleLyricsMode() },
                        onGenerateAiBrief = {
                            viewModel.generateAiBriefForActiveDocument { briefDoc ->
                                viewModel.openDocument(briefDoc, autoPlay = true)
                            }
                        },
                        onOpenVoicePicker = { showVoicePickerSheet = true }
                    )
                }
            }
        }

        // --- IMPORT CONTENT BOTTOM SHEET ---
        if (showImportSheet) {
            ImportContentBottomSheet(
                importState = importState,
                onDismiss = { showImportSheet = false },
                onImportWebUrl = { url ->
                    viewModel.importWebUrl(url) { doc ->
                        showImportSheet = false
                        viewModel.openDocument(doc, autoPlay = true)
                        isPlayerFullScreen = true
                    }
                },
                onImportDeviceUri = { uri ->
                    viewModel.importDeviceFile(uri) { doc ->
                        showImportSheet = false
                        viewModel.openDocument(doc, autoPlay = true)
                        isPlayerFullScreen = true
                    }
                },
                onImportPastedText = { title, author, body ->
                    viewModel.importPastedText(title, author, body) { doc ->
                        showImportSheet = false
                        viewModel.openDocument(doc, autoPlay = true)
                        isPlayerFullScreen = true
                    }
                },
                onClearError = { viewModel.clearImportError() }
            )
        }

        // --- PROFILE & THEME SETTINGS SHEET ---
        if (showProfileSheet) {
            val libraryCount = (libraryState as? DataUiState.Success)?.data?.size ?: 0
            ProfileAndThemeBottomSheet(
                displayName = displayName,
                email = user?.email,
                profile = userProfile,
                currentThemeMode = themeMode,
                libraryCount = libraryCount,
                offlineCount = offlineDownloads.size,
                activeVoiceName = playerState.voiceName,
                activeVoiceAccent = playerState.voiceAccent,
                isGuestMode = isGuestMode,
                isSigningIn = isUpgradingGuestAuth,
                signInError = guestSignInError,
                currentAppVersionLabel = viewModel.currentAppVersionLabel,
                updateState = updateState,
                updateNotificationsEnabled = updateNotificationsEnabled,
                onCheckForUpdates = { viewModel.checkForAppUpdates(manual = true) },
                onOpenUpdateSheet = {
                    displayUpdateInfo?.let { viewModel.markUpdateDetailsShown(it) }
                    showUpdateSheet = true
                },
                onToggleUpdateNotifications = { enabled ->
                    if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val hasPerm = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!hasPerm) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.setUpdateNotificationsEnabled(true)
                        }
                    } else {
                        viewModel.setUpdateNotificationsEnabled(enabled)
                    }
                },
                onSelectThemeMode = { mode -> viewModel.setThemeMode(mode) },
                onOpenVoicePicker = { showVoicePickerSheet = true },
                onSignInWithGoogle = {
                    guestSignInError = null
                    isUpgradingGuestAuth = true
                    onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {
                            isUpgradingGuestAuth = false
                            showProfileSheet = false
                            viewModel.stopPlayback()
                            onGuestSignedIn()
                        },
                        onAuthError = { msg ->
                            isUpgradingGuestAuth = false
                            guestSignInError = msg
                        },
                        scope = scope,
                        onAuthCancelled = {
                            isUpgradingGuestAuth = false
                        }
                    )
                },
                onSignOut = {
                    signOutUser(
                        credentialManager = credentialManager,
                        scope = scope,
                        onBeforeSignOut = {
                            viewModel.stopPlayback()
                            onSignedOut()
                        }
                    )
                },
                onDismiss = {
                    guestSignInError = null
                    showProfileSheet = false
                }
            )
        }

        // --- STUDIO VOICES PICKER & LIVE PREVIEW SHEET ---
        if (showVoicePickerSheet) {
            VoicePickerBottomSheet(
                voicesState = voicesState,
                selectedVoiceId = playerState.voiceId,
                previewingVoiceId = previewingVoiceId,
                previewLoadingVoiceId = previewLoadingVoiceId,
                onEnsureVoicesLoaded = { viewModel.ensureVoicesLoaded() },
                onRetryLoadVoices = { viewModel.loadVoices() },
                onPreviewVoice = { voice -> viewModel.previewVoice(voice) },
                onStopPreview = { viewModel.stopVoicePreview() },
                onSelectVoice = { voice ->
                    viewModel.selectVoice(voice)
                    showVoicePickerSheet = false
                },
                onDismiss = { showVoicePickerSheet = false }
            )
        }

        // --- APP UPDATE DETAILS & SAFE UPGRADE SHEET ---
        if (showUpdateSheet && displayUpdateInfo != null) {
            AppUpdateBottomSheet(
                info = displayUpdateInfo,
                currentVersionLabel = viewModel.currentAppVersionLabel,
                installState = effectiveInstallState,
                onInstallUpdate = { viewModel.startAppUpdate(displayUpdateInfo) },
                onCancelDownload = { viewModel.cancelAppUpdate() },
                onOpenInstallPermissionSettings = {
                    viewModel.openAppUpdateInstallPermissionSettings(context)
                },
                onOpenReleasePage = {
                    viewModel.openAvailableUpdate(context, displayUpdateInfo)
                },
                onDismiss = { showUpdateSheet = false }
            )
        }
    }
}
