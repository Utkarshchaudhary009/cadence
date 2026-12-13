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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.pybook.PyBookVoice
import com.example.ui.components.AnimatedAudioBars
import com.example.ui.components.EditorialListSkeleton
import com.example.ui.theme.LocalEditorialPalette
import com.example.ui.viewmodel.DataUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoicePickerBottomSheet(
    voicesState: DataUiState<List<PyBookVoice>>,
    selectedVoiceId: String,
    previewingVoiceId: String?,
    previewLoadingVoiceId: String?,
    onEnsureVoicesLoaded: () -> Unit,
    onRetryLoadVoices: () -> Unit,
    onPreviewVoice: (PyBookVoice) -> Unit,
    onStopPreview: () -> Unit,
    onSelectVoice: (PyBookVoice) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var selectedAccent by remember { mutableStateOf("All") }
    var selectedGender by remember { mutableStateOf("All") }

    LaunchedEffect(Unit) {
        onEnsureVoicesLoaded()
    }

    DisposableEffect(Unit) {
        onDispose {
            onStopPreview()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            onStopPreview()
            onDismiss()
        },
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            // Calm Editorial Header
            Text(
                text = "Studio Voices",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Tap play to preview any narrator, or tap a card to switch",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(14.dp))

            when (voicesState) {
                is DataUiState.Loading -> {
                    EditorialListSkeleton(count = 4, modifier = Modifier.padding(bottom = 24.dp))
                }

                is DataUiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = voicesState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = onRetryLoadVoices,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.onBackground,
                                    contentColor = MaterialTheme.colorScheme.background
                                )
                            ) {
                                Text("Try again")
                            }
                        }
                    }
                }

                is DataUiState.Success -> {
                    val allVoices = voicesState.data
                    val accents = remember(allVoices) {
                        listOf("All") + allVoices.map { it.accentBadge }.distinct().sorted()
                    }
                    val filteredVoices = remember(allVoices, searchQuery, selectedAccent, selectedGender) {
                        allVoices.filter { v ->
                            val matchesAccent = selectedAccent == "All" ||
                                v.accentBadge.equals(selectedAccent, ignoreCase = true)
                            val matchesGender = selectedGender == "All" ||
                                v.gender.equals(selectedGender, ignoreCase = true)
                            val q = searchQuery.trim()
                            val matchesQuery = q.isEmpty() ||
                                v.name.contains(q, ignoreCase = true) ||
                                v.accentBadge.contains(q, ignoreCase = true) ||
                                v.languageName.contains(q, ignoreCase = true)
                            matchesAccent && matchesGender && matchesQuery
                        }
                    }

                    // Search Field
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search voice or accent…") },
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
                            .testTag("voice_search_input")
                    )

                    Spacer(Modifier.height(10.dp))

                    // Single unified horizontal filter strip (Miller's & Hick's Law: no double stacked chip bars!)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(listOf("Female", "Male")) { gender ->
                            val selected = selectedGender == gender
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedGender = if (selected) "All" else gender
                                },
                                label = { Text(gender, style = MaterialTheme.typography.labelMedium) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("voice_gender_$gender")
                            )
                        }

                        item {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(20.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant)
                            )
                        }

                        items(accents) { accent ->
                            val selected = selectedAccent == accent
                            FilterChip(
                                selected = selected,
                                onClick = { selectedAccent = accent },
                                label = { Text(accent, style = MaterialTheme.typography.labelMedium) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.onSurface,
                                    selectedLabelColor = MaterialTheme.colorScheme.surface
                                ),
                                modifier = Modifier.testTag("voice_accent_$accent")
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    if (filteredVoices.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No voices match that filter.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 440.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            items(filteredVoices, key = { it.id }) { voice ->
                                VoiceCardRow(
                                    voice = voice,
                                    isSelected = voice.id == selectedVoiceId,
                                    isPreviewing = previewingVoiceId == voice.id,
                                    isPreviewLoading = previewLoadingVoiceId == voice.id,
                                    onPreviewClick = { onPreviewVoice(voice) },
                                    onSelectClick = {
                                        onStopPreview()
                                        onSelectVoice(voice)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceCardRow(
    voice: PyBookVoice,
    isSelected: Boolean,
    isPreviewing: Boolean,
    isPreviewLoading: Boolean,
    onPreviewClick: () -> Unit,
    onSelectClick: () -> Unit
) {
    val palette = LocalEditorialPalette.current
    val tintKey = when {
        voice.gender == "female" && voice.accent.contains("British", true) -> "MIST"
        voice.gender == "female" -> "BLUSH"
        voice.accent.contains("British", true) -> "INDIGO"
        else -> "SAGE"
    }
    val avatarBg = palette.tintForKey(tintKey)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onSelectClick)
            .testTag("voice_card_${voice.id}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(avatarBg),
                    contentAlignment = Alignment.Center
                ) {
                    if (isPreviewing) {
                        AnimatedAudioBars(
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Text(
                            text = voice.name.take(1).uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = voice.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isSelected) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Active voice",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${voice.accentBadge} · ${voice.gender.replaceFirstChar { it.uppercase() }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

                // 48dp Fitts's Law Live Preview Button
                Surface(
                    shape = CircleShape,
                    color = if (isPreviewing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onPreviewClick)
                        .testTag("voice_preview_btn_${voice.id}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        when {
                            isPreviewLoading -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            isPreviewing -> {
                                Icon(
                                    imageVector = Icons.Filled.Stop,
                                    contentDescription = "Stop preview of ${voice.name}",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Preview ${voice.name}",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = isPreviewing || isPreviewLoading) {
                Text(
                    text = "“${voice.sampleText}”",
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}
