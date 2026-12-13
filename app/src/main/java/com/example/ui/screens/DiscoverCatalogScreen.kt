package com.example.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.catalog.RssFeedItem
import com.example.data.catalog.WikipediaArticleItem
import com.example.data.model.SourceType
import com.example.data.pybook.PyBookCategory
import com.example.data.pybook.PyBookWork
import com.example.ui.components.EditorialCoverArt
import com.example.ui.components.EditorialListSkeleton
import com.example.ui.components.EditorialSegmentedBar
import com.example.ui.theme.LocalEditorialPalette
import com.example.ui.viewmodel.ActionUiState
import com.example.ui.viewmodel.DataUiState

private val FALLBACK_PYBOOK_CATEGORIES = listOf(
    PyBookCategory("all", "Top Picks"),
    PyBookCategory("fiction", "Fiction"),
    PyBookCategory("classics", "Classics"),
    PyBookCategory("philosophy", "Philosophy"),
    PyBookCategory("science", "Science"),
    PyBookCategory("history", "History"),
    PyBookCategory("business", "Business")
)

private val WIKIPEDIA_PROMPTS = listOf(
    "Stoicism",
    "Quantum Computing",
    "Ada Lovelace",
    "Voyager Program",
    "Renaissance"
)

private val RSS_CATEGORIES = listOf("All", "Essays", "Tech", "Science")

private sealed interface DiscoverPreviewItem {
    data class Work(val item: PyBookWork) : DiscoverPreviewItem
    data class Wiki(val item: WikipediaArticleItem) : DiscoverPreviewItem
    data class Rss(val item: RssFeedItem) : DiscoverPreviewItem
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverCatalogScreen(
    pyBookWorksState: DataUiState<List<PyBookWork>>,
    pyBookCategories: List<PyBookCategory>,
    wikipediaState: DataUiState<List<WikipediaArticleItem>>,
    rssState: DataUiState<List<RssFeedItem>>,
    catalogActionState: ActionUiState,
    onEnsurePyBookLoaded: () -> Unit,
    onLoadPyBook: (query: String, categoryId: String) -> Unit,
    onEnsureWikipediaLoaded: () -> Unit,
    onSearchWikipedia: (query: String) -> Unit,
    onEnsureRssLoaded: () -> Unit,
    onLoadRss: (category: String) -> Unit,
    onImportPyBookWork: (work: PyBookWork, asAiSummary: Boolean, onDone: () -> Unit) -> Unit,
    onImportWikipediaArticle: (article: WikipediaArticleItem, asAiSummary: Boolean, onDone: () -> Unit) -> Unit,
    onImportRssArticle: (item: RssFeedItem, asAiSummary: Boolean, onDone: () -> Unit) -> Unit,
    onClearCatalogActionError: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedChannel by rememberSaveable { mutableIntStateOf(0) } // 0=Books, 1=Deep Dives, 2=Feeds
    var bookQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategoryId by rememberSaveable { mutableStateOf("all") }
    var wikiQuery by rememberSaveable { mutableStateOf("") }
    var selectedWikiChip by rememberSaveable { mutableStateOf("Stoicism") }
    var selectedRssCategory by rememberSaveable { mutableStateOf("All") }

    var previewItem by remember { mutableStateOf<DiscoverPreviewItem?>(null) }
    val keyboardController = LocalSoftwareKeyboardController.current

    val categoryChips = remember(pyBookCategories) {
        if (pyBookCategories.isEmpty()) FALLBACK_PYBOOK_CATEGORIES
        else listOf(PyBookCategory("all", "Top Picks")) + pyBookCategories.take(10)
    }

    LaunchedEffect(selectedChannel) {
        when (selectedChannel) {
            0 -> onEnsurePyBookLoaded()
            1 -> onEnsureWikipediaLoaded()
            2 -> onEnsureRssLoaded()
        }
    }

    // Single unified scroll canvas: Header + Segmented Bar + Search/Filter + Feed (no pinned 5-layer chrome!)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp)
    ) {
        // --- 1. CALM EDITORIAL HEADER ---
        item {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text(
                    text = "Discover",
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Free books, deep-dive articles & daily essays",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                EditorialSegmentedBar(
                    options = listOf("Books", "Deep Dives", "Feeds"),
                    selectedIndex = selectedChannel,
                    onSelect = { selectedChannel = it },
                    testTagPrefix = "discover_channel"
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        // --- 2. CHANNEL SEARCH + SINGLE TOPIC ROW + CLEAN LIST ---
        when (selectedChannel) {
            0 -> {
                item {
                    OutlinedTextField(
                        value = bookQuery,
                        onValueChange = { bookQuery = it },
                        placeholder = { Text("Search books, authors, or topics…") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (bookQuery.isNotBlank()) {
                                TextButton(
                                    onClick = {
                                        keyboardController?.hide()
                                        onLoadPyBook(bookQuery, selectedCategoryId)
                                    },
                                    modifier = Modifier.testTag("pybook_search_submit")
                                ) {
                                    Text("Search")
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                onLoadPyBook(bookQuery, selectedCategoryId)
                            }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .testTag("pybook_search_input")
                    )

                    Spacer(Modifier.height(10.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(categoryChips, key = { it.id }) { cat ->
                            val selected = selectedCategoryId == cat.id
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedCategoryId = cat.id
                                    onLoadPyBook(bookQuery, cat.id)
                                },
                                label = { Text(cat.label, style = MaterialTheme.typography.labelMedium) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                                    selectedLabelColor = MaterialTheme.colorScheme.background
                                ),
                                modifier = Modifier.testTag("pybook_cat_${cat.id}")
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                }

                when (pyBookWorksState) {
                    is DataUiState.Loading -> {
                        item { EditorialListSkeleton(count = 5) }
                    }

                    is DataUiState.Error -> {
                        item {
                            CatalogErrorCard(
                                message = pyBookWorksState.message,
                                onRetry = { onLoadPyBook(bookQuery, selectedCategoryId) }
                            )
                        }
                    }

                    is DataUiState.Success -> {
                        if (pyBookWorksState.data.isEmpty()) {
                            item {
                                CatalogEmptyCard(
                                    title = "No books found",
                                    subtitle = "Try another author, title, or return to Top Picks."
                                )
                            }
                        } else {
                            items(pyBookWorksState.data, key = { "pybook_${it.id}" }) { work ->
                                PyBookWorkRow(
                                    work = work,
                                    onClick = {
                                        onClearCatalogActionError()
                                        previewItem = DiscoverPreviewItem.Work(work)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            1 -> {
                item {
                    OutlinedTextField(
                        value = wikiQuery,
                        onValueChange = { wikiQuery = it },
                        placeholder = { Text("Search any history, science, or biography…") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        leadingIcon = { Icon(Icons.Outlined.Public, contentDescription = null) },
                        trailingIcon = {
                            if (wikiQuery.isNotBlank()) {
                                TextButton(
                                    onClick = {
                                        keyboardController?.hide()
                                        onSearchWikipedia(wikiQuery.trim())
                                    },
                                    modifier = Modifier.testTag("wiki_search_submit")
                                ) {
                                    Text("Search")
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                val q = wikiQuery.trim().ifBlank { selectedWikiChip }
                                onSearchWikipedia(q)
                            }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .testTag("wiki_search_input")
                    )

                    Spacer(Modifier.height(10.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(WIKIPEDIA_PROMPTS) { prompt ->
                            val selected = selectedWikiChip == prompt && wikiQuery.isBlank()
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedWikiChip = prompt
                                    wikiQuery = ""
                                    onSearchWikipedia(prompt)
                                },
                                label = { Text(prompt, style = MaterialTheme.typography.labelMedium) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                                    selectedLabelColor = MaterialTheme.colorScheme.background
                                ),
                                modifier = Modifier.testTag("wiki_chip_$prompt")
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                }

                when (wikipediaState) {
                    is DataUiState.Loading -> {
                        item { EditorialListSkeleton(count = 5) }
                    }

                    is DataUiState.Error -> {
                        item {
                            CatalogErrorCard(
                                message = wikipediaState.message,
                                onRetry = { onSearchWikipedia(wikiQuery.ifBlank { selectedWikiChip }) }
                            )
                        }
                    }

                    is DataUiState.Success -> {
                        if (wikipediaState.data.isEmpty()) {
                            item {
                                CatalogEmptyCard(
                                    title = "No deep dives found",
                                    subtitle = "Try searching for a scientist, thinker, or topic."
                                )
                            }
                        } else {
                            items(wikipediaState.data, key = { "wiki_${it.pageId}_${it.title}" }) { article ->
                                WikipediaArticleRow(
                                    article = article,
                                    onClick = {
                                        onClearCatalogActionError()
                                        previewItem = DiscoverPreviewItem.Wiki(article)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            2 -> {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            items(RSS_CATEGORIES) { cat ->
                                val selected = selectedRssCategory == cat
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        selectedRssCategory = cat
                                        onLoadRss(cat)
                                    },
                                    label = { Text(cat, style = MaterialTheme.typography.labelMedium) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.onBackground,
                                        selectedLabelColor = MaterialTheme.colorScheme.background
                                    ),
                                    modifier = Modifier.testTag("rss_cat_$cat")
                                )
                            }
                        }
                        IconButton(
                            onClick = { onLoadRss(selectedRssCategory) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("rss_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh daily feeds",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                when (rssState) {
                    is DataUiState.Loading -> {
                        item { EditorialListSkeleton(count = 5) }
                    }

                    is DataUiState.Error -> {
                        item {
                            CatalogErrorCard(
                                message = rssState.message,
                                onRetry = { onLoadRss(selectedRssCategory) }
                            )
                        }
                    }

                    is DataUiState.Success -> {
                        items(rssState.data, key = { it.id }) { feedItem ->
                            RssFeedRow(
                                item = feedItem,
                                onClick = {
                                    onClearCatalogActionError()
                                    previewItem = DiscoverPreviewItem.Rss(feedItem)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // --- EDITORIAL PREVIEW & LISTEN / 3-MIN AI BRIEF SHEET ---
    val activePreview = previewItem
    if (activePreview != null) {
        val isBusy = catalogActionState is ActionUiState.Loading
        ModalBottomSheet(
            onDismissRequest = {
                if (!isBusy) {
                    onClearCatalogActionError()
                    previewItem = null
                }
            }
        ) {
            DiscoverPreviewSheetContent(
                preview = activePreview,
                actionState = catalogActionState,
                onListenFull = {
                    when (activePreview) {
                        is DiscoverPreviewItem.Work -> onImportPyBookWork(activePreview.item, false) {
                            previewItem = null
                        }
                        is DiscoverPreviewItem.Wiki -> onImportWikipediaArticle(activePreview.item, false) {
                            previewItem = null
                        }
                        is DiscoverPreviewItem.Rss -> onImportRssArticle(activePreview.item, false) {
                            previewItem = null
                        }
                    }
                },
                onGenerateAiBrief = {
                    when (activePreview) {
                        is DiscoverPreviewItem.Work -> onImportPyBookWork(activePreview.item, true) {
                            previewItem = null
                        }
                        is DiscoverPreviewItem.Wiki -> onImportWikipediaArticle(activePreview.item, true) {
                            previewItem = null
                        }
                        is DiscoverPreviewItem.Rss -> onImportRssArticle(activePreview.item, true) {
                            previewItem = null
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun PyBookWorkRow(
    work: PyBookWork,
    onClick: () -> Unit
) {
    val palette = LocalEditorialPalette.current
    val accents = listOf("BLUSH", "SAGE", "SAND", "MIST", "INDIGO")
    val accentKey = accents[kotlin.math.abs(work.id.hashCode()) % accents.size]
    val thumbBg = palette.tintForKey(accentKey)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("pybook_work_${work.id}")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 62.dp, height = 82.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(thumbBg),
                contentAlignment = Alignment.Center
            ) {
                EditorialCoverArt(
                    title = work.title,
                    author = work.primaryAuthor,
                    coverKey = "midnight_atlas",
                    sourceType = SourceType.BOOK,
                    accentKey = accentKey,
                    coverImageUrl = work.coverUrl,
                    cornerRadius = 8.dp,
                    elevation = 3.dp,
                    modifier = Modifier.size(width = 48.dp, height = 68.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                val meta = buildString {
                    append(work.sourceLabel)
                    if (work.year != null) append(" · ${work.year}")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (work.isFreeAccess) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "FREE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = work.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = work.primaryAuthor,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WikipediaArticleRow(
    article: WikipediaArticleItem,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("wiki_article_${article.pageId}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            EditorialCoverArt(
                title = article.title,
                author = "Wikipedia",
                coverKey = "blue_horizon",
                sourceType = SourceType.ARTICLE,
                accentKey = "INDIGO",
                coverImageUrl = article.thumbnailUrl,
                cornerRadius = 12.dp,
                elevation = 2.dp,
                modifier = Modifier.size(62.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Wikipedia",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = article.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = article.extractSnippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RssFeedRow(
    item: RssFeedItem,
    onClick: () -> Unit
) {
    val accent = when (item.category) {
        "Essays" -> "SAND"
        "Science" -> "SAGE"
        else -> "MIST"
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("rss_item_${item.id}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.RssFeed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "${item.publisher} · ${item.publishedLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.snippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!item.imageUrl.isNullOrBlank()) {
                Spacer(Modifier.width(12.dp))
                EditorialCoverArt(
                    title = item.title,
                    author = item.publisher,
                    coverKey = "amber_essays",
                    sourceType = SourceType.ARTICLE,
                    accentKey = accent,
                    coverImageUrl = item.imageUrl,
                    cornerRadius = 12.dp,
                    elevation = 2.dp,
                    modifier = Modifier.size(62.dp)
                )
            }
        }
    }
}

@Composable
private fun DiscoverPreviewSheetContent(
    preview: DiscoverPreviewItem,
    actionState: ActionUiState,
    onListenFull: () -> Unit,
    onGenerateAiBrief: () -> Unit
) {
    val isBusy = actionState is ActionUiState.Loading
    val title: String
    val subtitle: String
    val badge: String
    val description: String
    val coverUrl: String?
    val fallbackCoverKey: String
    val accentKey: String
    val sourceType: SourceType

    when (preview) {
        is DiscoverPreviewItem.Work -> {
            title = preview.item.title
            subtitle = preview.item.primaryAuthor
            badge = preview.item.sourceLabel
            description = preview.item.description?.takeIf { it.isNotBlank() }
                ?: if (preview.item.subjects.isNotEmpty()) {
                    "Topics: ${preview.item.subjects.joinToString(" · ")}. Chapters are prepared automatically for synced voice narration."
                } else {
                    "Full edition organized into chapters for synced audio listening."
                }
            coverUrl = preview.item.coverUrl
            fallbackCoverKey = "midnight_atlas"
            accentKey = "BLUSH"
            sourceType = SourceType.BOOK
        }
        is DiscoverPreviewItem.Wiki -> {
            title = preview.item.title
            subtitle = "Wikipedia"
            badge = "Deep Dive"
            description = preview.item.extractSnippet
            coverUrl = preview.item.thumbnailUrl
            fallbackCoverKey = "blue_horizon"
            accentKey = "INDIGO"
            sourceType = SourceType.ARTICLE
        }
        is DiscoverPreviewItem.Rss -> {
            title = preview.item.title
            subtitle = "${preview.item.publisher} · ${preview.item.publishedLabel}"
            badge = preview.item.category
            description = preview.item.snippet
            coverUrl = preview.item.imageUrl
            fallbackCoverKey = "amber_essays"
            accentKey = "SAND"
            sourceType = SourceType.ARTICLE
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .navigationBarsPadding()
    ) {
        Row(verticalAlignment = Alignment.Top) {
            EditorialCoverArt(
                title = title,
                author = subtitle,
                coverKey = fallbackCoverKey,
                sourceType = sourceType,
                accentKey = accentKey,
                coverImageUrl = coverUrl,
                cornerRadius = 12.dp,
                elevation = 6.dp,
                modifier = Modifier.size(width = 76.dp, height = 106.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(20.dp))

        if (actionState is ActionUiState.Loading) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = actionState.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        } else {
            if (actionState is ActionUiState.Error) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Text(
                        text = actionState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = onListenFull,
                enabled = !isBusy,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("discover_listen_full_cta")
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Listen Full Edition", style = MaterialTheme.typography.titleSmall)
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = onGenerateAiBrief,
                enabled = !isBusy,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("discover_ai_brief_cta")
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Listen to 3-Min AI Brief",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(Modifier.height(22.dp))
    }
}

@Composable
private fun CatalogErrorCard(
    message: String,
    onRetry: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onRetry,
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

@Composable
private fun CatalogEmptyCard(
    title: String,
    subtitle: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
