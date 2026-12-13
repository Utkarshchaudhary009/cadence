package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.TextSegmenter
import com.example.data.model.AudioBookmark
import com.example.ui.components.EditorialCoverArt
import com.example.ui.components.LiveWaveformCanvas
import com.example.ui.viewmodel.ActionUiState
import com.example.ui.viewmodel.LyricsDisplayMode
import com.example.ui.viewmodel.PlayerUiState
import com.example.ui.viewmodel.SleepTimerOption
import kotlin.math.abs
import kotlin.math.roundToInt

private val SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    playerState: PlayerUiState,
    bookmarks: List<AudioBookmark>,
    isOfflineDownloaded: Boolean,
    aiBriefState: ActionUiState,
    onNavigateBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekSentence: (Int) -> Unit,
    onSeekFraction: (Float) -> Unit,
    onSkipChapter: (Int) -> Unit,
    onJumpChapter: (Int) -> Unit,
    onChangeSpeed: (Float) -> Unit,
    onSelectSleepTimer: (SleepTimerOption) -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleOfflineDownload: () -> Unit,
    onToggleLyricsMode: () -> Unit,
    onGenerateAiBrief: () -> Unit,
    onOpenVoicePicker: () -> Unit
) {
    BackHandler(onBack = onNavigateBack)

    val doc = playerState.document ?: return
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }

    val isCurrentSentenceBookmarked = remember(bookmarks, doc.id, playerState.chapterIndex, playerState.sentenceIndex) {
        bookmarks.any {
            it.itemId == doc.id &&
                it.chapterIndex == playerState.chapterIndex &&
                it.sentenceIndex == playerState.sentenceIndex
        }
    }

    val rawChapterTitle = playerState.currentChapterTitle
    val chapterHeading = rawChapterTitle.substringBefore("·").trim().ifBlank { "Chapter ${playerState.chapterIndex + 1}" }
    val isFullLyrics = playerState.lyricsMode == LyricsDisplayMode.FULL_SCREEN_LYRICS
    val lyricsListState = rememberLazyListState()
    val chapterCount = doc.chapters.size.coerceAtLeast(1)
    val overallBookProgress = remember(playerState.chapterIndex, playerState.chapterProgress, chapterCount) {
        ((playerState.chapterIndex + playerState.chapterProgress.coerceIn(0f, 1f)) / chapterCount).coerceIn(0f, 1f)
    }
    val remainingChapterSeconds = (playerState.totalSeconds - playerState.elapsedSeconds).coerceAtLeast(0)

    // Spotify-lyrics style smooth auto-centering when the spoken sentence advances
    LaunchedEffect(playerState.sentenceIndex, playerState.chapterIndex, playerState.lyricsMode) {
        if (playerState.sentences.isNotEmpty() && !lyricsListState.isScrollInProgress) {
            val targetIndex = playerState.sentenceIndex.coerceIn(0, playerState.sentences.lastIndex)
            lyricsListState.animateScrollToItem(
                index = (targetIndex - 1).coerceAtLeast(0)
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LinearProgressIndicator(
                progress = { overallBookProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                drawStopIndicator = {}
            )

            // --- 1. ULTRA-CLEAN TOP BAR (Hick's Law: ONLY Dismiss, Chapter Title, Bookmark, More) ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("player_back_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Minimize player",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // Centered Book & Chapter selector
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = doc.chapters.size > 1) { showChaptersSheet = true }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("player_chapter_header")
                ) {
                    Text(
                        text = doc.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    val subLabel = if (doc.chapters.size > 1) {
                        "Chapter ${playerState.chapterIndex + 1} of ${doc.chapters.size}"
                    } else {
                        doc.author
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = subLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (doc.chapters.size > 1) {
                            Icon(
                                imageVector = Icons.Filled.ExpandMore,
                                contentDescription = "Open chapters",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(start = 2.dp)
                                    .size(14.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("player_bookmark_button")
                ) {
                    Icon(
                        imageVector = if (isCurrentSentenceBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (isCurrentSentenceBookmarked) "Remove highlight" else "Save highlight",
                        tint = if (isCurrentSentenceBookmarked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onBackground
                    )
                }

                IconButton(
                    onClick = { showMoreSheet = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("player_more_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreHoriz,
                        contentDescription = "More audio options",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            // --- 2. EDITORIAL COVER + LIVE WAVEFORM STAGE (Collapses smoothly in Full Lyrics Mode) ---
            AnimatedVisibility(
                visible = !isFullLyrics,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = chapterHeading,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp)
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LiveWaveformCanvas(
                            isPlaying = playerState.isPlaying,
                            playbackSpeed = playerState.playbackSpeed,
                            strokeColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp)
                        )
                        EditorialCoverArt(
                            title = doc.title,
                            author = doc.author,
                            coverKey = doc.coverKey,
                            sourceType = doc.parsedSourceType,
                            accentKey = doc.accentKey,
                            coverImageUrl = doc.coverImageUrl,
                            cornerRadius = 16.dp,
                            elevation = 14.dp,
                            modifier = Modifier.size(width = 132.dp, height = 188.dp)
                        )
                    }
                }
            }

            if (playerState.playerError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = playerState.playerError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }

            // --- 3. SPOTIFY-LYRICS SYNCED SCROLLING CANVAS (Peak-End Moment) ---
            val bgColor = MaterialTheme.colorScheme.background
            val inkColor = MaterialTheme.colorScheme.onBackground
            val accentColor = MaterialTheme.colorScheme.primary

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp)
            ) {
                LazyColumn(
                    state = lyricsListState,
                    contentPadding = PaddingValues(vertical = if (isFullLyrics) 44.dp else 24.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isFullLyrics) 20.dp else 12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("lyrics_scroll_list")
                ) {
                    itemsIndexed(
                        items = playerState.sentences,
                        key = { index, _ -> "${playerState.chapterIndex}_$index" }
                    ) { index, sentence ->
                        val isActive = index == playerState.sentenceIndex
                        val distance = abs(index - playerState.sentenceIndex)
                        val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
                        val lineAlpha = when {
                            isActive -> 1f
                            distance == 1 -> 1f
                            distance == 2 -> 0.86f
                            else -> 0.72f
                        }

                        val styledLine = remember(sentence, isActive, playerState.activeWordRange, inkColor, accentColor, inactiveColor, lineAlpha) {
                            buildAnnotatedString {
                                if (!isActive) {
                                    withStyle(
                                        SpanStyle(
                                            color = inactiveColor.copy(alpha = lineAlpha),
                                            fontWeight = if (distance <= 1) FontWeight.Medium else FontWeight.Normal
                                        )
                                    ) {
                                        append(sentence)
                                    }
                                } else {
                                    val range = playerState.activeWordRange
                                    if (range != null && range.first >= 0 && range.last < sentence.length) {
                                        val before = sentence.substring(0, range.first)
                                        val activeWord = sentence.substring(range.first, (range.last + 1).coerceAtMost(sentence.length))
                                        val after = sentence.substring((range.last + 1).coerceAtMost(sentence.length))

                                        withStyle(SpanStyle(color = inkColor.copy(alpha = 0.9f), fontWeight = FontWeight.Medium)) {
                                            append(before)
                                        }
                                        withStyle(
                                            SpanStyle(
                                                color = accentColor,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        ) {
                                            append(activeWord)
                                        }
                                        withStyle(SpanStyle(color = inkColor.copy(alpha = 0.9f), fontWeight = FontWeight.Medium)) {
                                            append(after)
                                        }
                                    } else {
                                        withStyle(
                                            SpanStyle(
                                                color = inkColor,
                                                fontWeight = FontWeight.Bold
                                            )
                                        ) {
                                            append(sentence)
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = styledLine,
                            style = if (isFullLyrics) {
                                MaterialTheme.typography.titleMedium.copy(
                                    fontSize = if (isActive) 22.sp else 18.sp,
                                    lineHeight = if (isActive) 32.sp else 28.sp
                                )
                            } else {
                                MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = if (isActive) 17.sp else 15.sp,
                                    lineHeight = 25.sp
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isActive) accentColor.copy(alpha = 0.07f) else Color.Transparent
                                )
                                .clickable { onSeekSentence(index) }
                                .padding(vertical = 5.dp, horizontal = 6.dp)
                                .testTag("lyrics_sentence_$index")
                        )
                    }
                }

                // Soft editorial top & bottom gradient masks
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(bgColor, bgColor.copy(alpha = 0f))))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(bgColor.copy(alpha = 0f), bgColor)))
                )
            }

            // --- 4. BOTTOM THUMB ZONE (Fitts's Law: Scrubber + Centered 64dp Play + 4-Item Utility Dock) ---
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Chapter ${playerState.chapterIndex + 1} of $chapterCount",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${TextSegmenter.formatTime(remainingChapterSeconds)} left",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(4.dp))

                // Scrubber bar with a tactile thumb and slim editorial track
                Slider(
                    value = playerState.chapterProgress.coerceIn(0f, 1f),
                    onValueChange = onSeekFraction,
                    thumb = {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onBackground)
                                .border(3.dp, MaterialTheme.colorScheme.background, CircleShape)
                        )
                    },
                    track = { state ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(state.value.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onBackground)
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .testTag("player_progress_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = TextSegmenter.formatTime(playerState.elapsedSeconds),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${(playerState.chapterProgress.coerceIn(0f, 1f) * 100).roundToInt()}% · ${TextSegmenter.formatTime(playerState.totalSeconds)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(6.dp))

                // Primary Transport Row: Prev — [64dp Play/Pause] — Next
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    IconButton(
                        onClick = {
                            if (playerState.sentenceIndex > 0) {
                                onSeekSentence(playerState.sentenceIndex - 1)
                            } else {
                                onSkipChapter(-1)
                            }
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("player_prev_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipPrevious,
                            contentDescription = "Previous line",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    // Dominant 64dp Circular Play / Pause with integrated buffering ring
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.onBackground,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onTogglePlayPause)
                            .testTag("player_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (playerState.isBuffering) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 2.6.dp,
                                    color = MaterialTheme.colorScheme.background
                                )
                            } else {
                                Icon(
                                    imageVector = if (playerState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                                    tint = MaterialTheme.colorScheme.background,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            if (playerState.sentenceIndex + 1 < playerState.sentences.size) {
                                onSeekSentence(playerState.sentenceIndex + 1)
                            } else {
                                onSkipChapter(1)
                            }
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("player_next_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipNext,
                            contentDescription = "Next line",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                // 4-Item Balanced Utility Dock (Speed · Voice · Lyrics · Sleep)
                val speedLabel = if (playerState.playbackSpeed % 1f == 0f) {
                    "${playerState.playbackSpeed.toInt()}x"
                } else {
                    "${playerState.playbackSpeed}x"
                }
                val sleepLabel = when {
                    playerState.sleepTimerRemainingSeconds != null -> TextSegmenter.formatTime(playerState.sleepTimerRemainingSeconds)
                    playerState.sleepTimerOption == SleepTimerOption.END_OF_CHAPTER -> "Ch. end"
                    else -> "Sleep"
                }
                val voiceLabel = "Voice"

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlayerDockButton(
                        icon = Icons.Outlined.Speed,
                        label = speedLabel,
                        active = abs(playerState.playbackSpeed - 1.0f) > 0.05f,
                        onClick = { showSpeedSheet = true },
                        testTag = "player_speed_button",
                        modifier = Modifier.weight(1f)
                    )
                    PlayerDockButton(
                        icon = Icons.Outlined.RecordVoiceOver,
                        label = voiceLabel,
                        active = playerState.isUsingOfflineVoice || playerState.voiceId != "af_heart",
                        onClick = onOpenVoicePicker,
                        testTag = "player_voice_pill",
                        modifier = Modifier.weight(1f)
                    )
                    PlayerDockButton(
                        icon = Icons.Outlined.MenuBook,
                        label = "Lyrics",
                        active = isFullLyrics,
                        onClick = onToggleLyricsMode,
                        testTag = "player_lyrics_mode_toggle",
                        modifier = Modifier.weight(1f)
                    )
                    PlayerDockButton(
                        icon = Icons.Outlined.Bedtime,
                        label = sleepLabel,
                        active = playerState.sleepTimerOption != SleepTimerOption.OFF,
                        onClick = { showSleepSheet = true },
                        testTag = "player_sleep_timer_button",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    // --- MORE OPTIONS SHEET (Progressive Disclosure: Offline, 3-Min AI Brief, Chapters) ---
    if (showMoreSheet) {
        ModalBottomSheet(onDismissRequest = { showMoreSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .navigationBarsPadding()
            ) {
                Text(
                    text = "Listening Options",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(14.dp))

                PlayerSheetActionRow(
                    icon = if (isOfflineDownloaded) Icons.Filled.DownloadDone else Icons.Outlined.DownloadForOffline,
                    title = if (isOfflineDownloaded) "Saved for offline listening" else "Download for offline",
                    subtitle = if (isOfflineDownloaded) "Tap to remove from device storage" else "Listen anytime without internet",
                    iconTint = if (isOfflineDownloaded) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        onToggleOfflineDownload()
                        showMoreSheet = false
                    },
                    testTag = "player_offline_button"
                )

                Spacer(Modifier.height(8.dp))

                PlayerSheetActionRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = if (aiBriefState is ActionUiState.Loading) "Writing 3-min AI brief…" else "Create 3-Min AI Audio Brief",
                    subtitle = "Condense this listen into key spoken takeaways",
                    iconTint = MaterialTheme.colorScheme.primary,
                    isBusy = aiBriefState is ActionUiState.Loading,
                    onClick = {
                        if (aiBriefState !is ActionUiState.Loading) {
                            showMoreSheet = false
                            onGenerateAiBrief()
                        }
                    },
                    testTag = "player_ai_brief_button"
                )

                if (doc.chapters.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    PlayerSheetActionRow(
                        icon = Icons.Outlined.FormatListNumbered,
                        title = "Chapters (${doc.chapters.size})",
                        subtitle = "Currently on Chapter ${playerState.chapterIndex + 1}",
                        iconTint = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            showMoreSheet = false
                            showChaptersSheet = true
                        },
                        testTag = "player_open_chapters_row"
                    )
                }

                Spacer(Modifier.height(22.dp))
            }
        }
    }

    // --- SPEED SELECTOR SHEET ---
    if (showSpeedSheet) {
        ModalBottomSheet(onDismissRequest = { showSpeedSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .navigationBarsPadding()
            ) {
                Text(
                    text = "Narration Speed",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Pick a comfortable pace for fiction or fast study.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SPEED_OPTIONS.forEach { spd ->
                        val selected = abs(playerState.playbackSpeed - spd) < 0.05f
                        val label = if (spd % 1f == 0f) "${spd.toInt()}x" else "${spd}x"
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onChangeSpeed(spd)
                                    showSpeedSheet = false
                                }
                                .testTag("speed_option_$label")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // --- SLEEP TIMER SHEET ---
    if (showSleepSheet) {
        ModalBottomSheet(onDismissRequest = { showSleepSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .navigationBarsPadding()
            ) {
                Text(
                    text = "Sleep Timer",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Pause narration automatically when time is up.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                SleepTimerOption.entries.forEach { option ->
                    val isSelected = playerState.sleepTimerOption == option
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                else Color.Transparent
                            )
                            .clickable {
                                onSelectSleepTimer(option)
                                showSleepSheet = false
                            }
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                            .testTag("sleep_option_${option.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // --- CHAPTER SELECTOR SHEET ---
    if (showChaptersSheet) {
        ModalBottomSheet(onDismissRequest = { showChaptersSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp)
                    .navigationBarsPadding()
            ) {
                Text(
                    text = "Chapters (${doc.chapters.size})",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Jump to any chapter, or keep listening in order.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    itemsIndexed(doc.chapters) { idx, chapter ->
                        val isCurrent = idx == playerState.chapterIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isCurrent) MaterialTheme.colorScheme.surfaceVariant
                                    else Color.Transparent
                                )
                                .clickable {
                                    onJumpChapter(idx)
                                    showChaptersSheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(32.dp)
                            )
                            Text(
                                text = chapter.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isCurrent) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${(playerState.chapterProgress.coerceIn(0f, 1f) * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        if (idx < doc.chapters.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun PlayerDockButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = if (active) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)) else null,
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(19.dp)
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PlayerSheetActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    iconTint: Color,
    isBusy: Boolean = false,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.2.dp,
                    color = iconTint
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
