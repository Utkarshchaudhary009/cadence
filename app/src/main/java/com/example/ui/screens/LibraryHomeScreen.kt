package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import coil.compose.AsyncImage
import com.example.data.model.AiRecommendation
import com.example.data.model.AudioDocument
import com.example.data.model.SourceType
import com.example.ui.components.EditorialCoverArt
import com.example.ui.components.EditorialListSkeleton
import com.example.ui.theme.LocalEditorialPalette
import com.example.ui.viewmodel.ActionUiState
import com.example.ui.viewmodel.DataUiState
import com.example.ui.viewmodel.PlayerUiState

@Composable
fun LibraryHomeScreen(
    libraryState: DataUiState<List<AudioDocument>>,
    playerState: PlayerUiState,
    aiRecommendations: List<AiRecommendation>,
    aiRefreshState: ActionUiState,
    offlineDownloadedIds: Set<String>,
    userPhotoUrl: String?,
    userDisplayName: String,
    onOpenDocument: (AudioDocument) -> Unit,
    onResumeActivePlayer: () -> Unit,
    onPlayAiRecommendation: (AiRecommendation) -> Unit,
    onRefreshAiRecommendations: () -> Unit,
    onOpenImportSheet: () -> Unit,
    onOpenDiscover: () -> Unit,
    onOpenProfileSheet: () -> Unit,
    onDeleteDocument: (AudioDocument) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showAllLibrary by remember { mutableStateOf(false) }

    val libraryDocs = (libraryState as? DataUiState.Success)?.data.orEmpty()
    val filteredLibrary = remember(libraryDocs, searchQuery) {
        if (searchQuery.isBlank()) libraryDocs
        else libraryDocs.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.author.contains(searchQuery, ignoreCase = true) ||
                it.category.contains(searchQuery, ignoreCase = true)
        }
    }

    // Fitts's Law & Hick's Law: Single unmistakable "Continue Listening" hero
    val continueDoc = remember(playerState.document, libraryDocs) {
        playerState.document
            ?: libraryDocs.firstOrNull { it.progressFraction > 0.01 && it.progressFraction < 0.99 }
            ?: libraryDocs.firstOrNull()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // --- 1. CALM TOP BAR (Brand Wordmark + Single Add Pill + Search + Avatar) ---
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Cadence",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Single canonical "Add" action (replaces colliding FAB)
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .height(44.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(onClick = onOpenImportSheet)
                            .testTag("top_import_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "Add PDF, URL, or text",
                                tint = MaterialTheme.colorScheme.background,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Add",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.background
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            searchExpanded = !searchExpanded
                            if (!searchExpanded) searchQuery = ""
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("top_search_toggle")
                    ) {
                        Icon(
                            imageVector = if (searchExpanded) Icons.Filled.Close else Icons.Outlined.Search,
                            contentDescription = "Search your library",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    // Profile Avatar
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenProfileSheet)
                            .testTag("profile_avatar_button")
                    ) {
                        if (!userPhotoUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = userPhotoUrl,
                                contentDescription = "Profile and settings",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = userDisplayName.take(1).uppercase().ifBlank { "C" },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- EXPANDABLE SEARCH ---
        item {
            AnimatedVisibility(visible = searchExpanded) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search your books and notes…") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 12.dp)
                        .testTag("search_text_field")
                )
            }
        }

        // --- 2. CONTINUE LISTENING HERO (Single Primary Focal Action — Fitts's Law) ---
        if (searchQuery.isBlank() && continueDoc != null && libraryState is DataUiState.Success) {
            item {
                val isCurrentlyLoaded = playerState.document?.id == continueDoc.id
                ContinueListeningCard(
                    document = continueDoc,
                    isPlayingNow = isCurrentlyLoaded && playerState.isPlaying,
                    progressFraction = if (isCurrentlyLoaded) playerState.overallBookProgress else continueDoc.progressFraction.toFloat(),
                    onPlayClick = {
                        if (isCurrentlyLoaded) onResumeActivePlayer() else onOpenDocument(continueDoc)
                    }
                )
                Spacer(Modifier.height(24.dp))
            }
        }

        // --- 3. YOUR LIBRARY (Iconic Editorial Pastel-Slab Carousel) ---
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Library",
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (filteredLibrary.isNotEmpty()) {
                    TextButton(
                        onClick = { showAllLibrary = !showAllLibrary },
                        modifier = Modifier.testTag("library_see_all_button")
                    ) {
                        Text(
                            text = if (showAllLibrary) "Shelf view" else "See all (${filteredLibrary.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        item {
            when (libraryState) {
                is DataUiState.Loading -> {
                    EditorialListSkeleton(
                        count = 3,
                        modifier = Modifier.testTag("library_skeleton")
                    )
                }

                is DataUiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        Text(
                            text = libraryState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }

                is DataUiState.Success -> {
                    if (filteredLibrary.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = if (searchQuery.isNotBlank()) "No matches in your library" else "Your library is empty",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Add a PDF, web link, or note. Or explore free classics and essays in Discover.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = onOpenImportSheet,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.onBackground,
                                        contentColor = MaterialTheme.colorScheme.background
                                    )
                                ) {
                                    Text("Add your first listen")
                                }
                                TextButton(onClick = onOpenDiscover) {
                                    Text(
                                        text = "Or browse free books",
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    } else if (!showAllLibrary) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.testTag("library_carousel")
                        ) {
                            items(filteredLibrary, key = { it.id }) { doc ->
                                LibraryHeroCard(
                                    document = doc,
                                    isOffline = offlineDownloadedIds.contains(doc.id),
                                    onClick = { onOpenDocument(doc) }
                                )
                            }
                        }
                    } else {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 20.dp)
                        ) {
                            filteredLibrary.forEach { doc ->
                                LibraryCompactRow(
                                    document = doc,
                                    isOffline = offlineDownloadedIds.contains(doc.id),
                                    onClick = { onOpenDocument(doc) },
                                    onDelete = { onDeleteDocument(doc) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- 4. PICKED FOR YOU (Concise AI Picks — Miller's Law: Max 4 Cards, Zero Duplication) ---
        if (searchQuery.isBlank()) {
            item {
                Spacer(Modifier.height(28.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Picked for You",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    TextButton(
                        onClick = onRefreshAiRecommendations,
                        enabled = aiRefreshState !is ActionUiState.Loading,
                        modifier = Modifier.testTag("refresh_ai_picks_button")
                    ) {
                        if (aiRefreshState is ActionUiState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Refresh", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            item {
                if (aiRefreshState is ActionUiState.Error) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = aiRefreshState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (aiRecommendations.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Personal Audio Picks",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Short audio essays tailored to what you read and bookmark.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Button(
                                onClick = onRefreshAiRecommendations,
                                enabled = aiRefreshState !is ActionUiState.Loading,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.onBackground,
                                    contentColor = MaterialTheme.colorScheme.background
                                ),
                                modifier = Modifier.testTag("generate_ai_picks_cta")
                            ) {
                                Text(if (aiRefreshState is ActionUiState.Loading) "…" else "Curate")
                            }
                        }
                    }
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.testTag("ai_recommendations_row")
                    ) {
                        items(aiRecommendations.take(4), key = { it.id }) { rec ->
                            AiRecommendationCard(
                                recommendation = rec,
                                onListenClick = { onPlayAiRecommendation(rec) }
                            )
                        }
                    }
                }
            }

            // --- 5. CALM GATEWAY TO DISCOVER (Replaces duplicate Explore catalog!) ---
            item {
                Spacer(Modifier.height(24.dp))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onOpenDiscover)
                        .testTag("home_browse_discover_card")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Explore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Explore Free Books & Feeds",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Classics, deep-dive articles & daily essays",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Go to Discover",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueListeningCard(
    document: AudioDocument,
    isPlayingNow: Boolean,
    progressFraction: Float,
    onPlayClick: () -> Unit
) {
    val palette = LocalEditorialPalette.current
    val tint = palette.tintForKey(document.accentKey)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = tint,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onPlayClick)
            .testTag("continue_listening_card")
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EditorialCoverArt(
                title = document.title,
                author = document.author,
                coverKey = document.coverKey,
                sourceType = document.parsedSourceType,
                accentKey = document.accentKey,
                coverImageUrl = document.coverImageUrl,
                cornerRadius = 12.dp,
                elevation = 8.dp,
                modifier = Modifier.size(width = 66.dp, height = 94.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        isPlayingNow -> "NOW LISTENING"
                        progressFraction >= 0.99f -> "LISTEN AGAIN"
                        progressFraction > 0.01f -> "CONTINUE LISTENING"
                        else -> "START LISTENING"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val pct = (progressFraction.coerceIn(0f, 1f) * 100).roundToInt()
                val finished = progressFraction >= 0.999f
                val remainingMin = ((1f - progressFraction.coerceIn(0f, 1f)) * document.estimatedMinutes)
                    .roundToInt()
                    .coerceAtLeast(0)
                Text(
                    text = when {
                        finished -> "${document.author} · Finished"
                        pct > 0 -> "${document.author} · $pct% · $remainingMin min left"
                        else -> "${document.author} · ${document.estimatedMinutes} min"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.onSurface,
                    trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                    drawStopIndicator = {}
                )
            }
            Spacer(Modifier.width(12.dp))
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = if (progressFraction > 0.01f) "Resume ${document.title}" else "Start ${document.title}",
                        tint = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryHeroCard(
    document: AudioDocument,
    isOffline: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalEditorialPalette.current
    val backdropTint = palette.tintForKey(document.accentKey)

    Box(
        modifier = Modifier
            .width(176.dp)
            .padding(top = 18.dp)
            .clickable(onClick = onClick)
            .testTag("library_card_${document.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(backdropTint)
                .padding(top = 172.dp, start = 14.dp, end = 14.dp, bottom = 14.dp)
        ) {
            Text(
                text = document.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = document.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isOffline) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.DownloadDone,
                        contentDescription = "Available offline",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            val progress = document.progressFraction.toFloat().coerceIn(0f, 1f)
            val pct = (progress * 100).roundToInt()
            val finished = progress >= 0.999f
            val remainingMin = ((1f - progress) * document.estimatedMinutes).roundToInt().coerceAtLeast(0)
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    finished -> "Finished · ${document.estimatedMinutes} min"
                    pct > 0 -> "$pct% · $remainingMin min left"
                    else -> "Not started · ${document.estimatedMinutes} min"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.onSurface,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                drawStopIndicator = {}
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-16).dp)
        ) {
            EditorialCoverArt(
                title = document.title,
                author = document.author,
                coverKey = document.coverKey,
                sourceType = document.parsedSourceType,
                accentKey = document.accentKey,
                coverImageUrl = document.coverImageUrl,
                cornerRadius = 14.dp,
                elevation = 10.dp,
                modifier = Modifier.size(width = 122.dp, height = 174.dp)
            )
            Icon(
                imageVector = Icons.Filled.Bookmark,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 10.dp)
                    .offset(y = (-3).dp)
                    .size(20.dp)
            )
        }
    }
}

@Composable
private fun LibraryCompactRow(
    document: AudioDocument,
    isOffline: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EditorialCoverArt(
                title = document.title,
                author = document.author,
                coverKey = document.coverKey,
                sourceType = document.parsedSourceType,
                accentKey = document.accentKey,
                coverImageUrl = document.coverImageUrl,
                cornerRadius = 10.dp,
                elevation = 3.dp,
                modifier = Modifier.size(width = 50.dp, height = 68.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${document.author} · ${document.estimatedMinutes} min",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { document.progressFraction.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth(0.8f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    drawStopIndicator = {}
                )
            }
            if (isOffline) {
                Icon(
                    imageVector = Icons.Filled.DownloadDone,
                    contentDescription = "Offline ready",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Remove from library",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AiRecommendationCard(
    recommendation: AiRecommendation,
    onListenClick: () -> Unit
) {
    val palette = LocalEditorialPalette.current
    val tint = palette.tintForKey(recommendation.accentKey)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = tint,
        modifier = Modifier
            .width(264.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onListenClick)
            .testTag("ai_rec_card_${recommendation.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EditorialCoverArt(
                    title = recommendation.title,
                    author = recommendation.author,
                    coverKey = recommendation.coverKey,
                    sourceType = SourceType.AI_ESSAY,
                    accentKey = recommendation.accentKey,
                    cornerRadius = 10.dp,
                    elevation = 4.dp,
                    modifier = Modifier.size(width = 52.dp, height = 72.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${recommendation.category} · ${recommendation.estimatedMinutes}m",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = recommendation.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = recommendation.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = recommendation.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
