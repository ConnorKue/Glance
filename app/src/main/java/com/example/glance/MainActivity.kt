package com.example.glance

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.glance.ui.theme.GlanceTheme
import com.prof18.rssparser.RssParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {

    private lateinit var sDao: SourceDao
    private lateinit var iDao: ItemDao
    private lateinit var refreshPrefs: RefreshPrefs

    //true while a refresh is running, so overlapping resumes don't start a second one
    private var isRefreshing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val db = AppDatabase.getInstance(this)
        sDao = db.sourceDao()
        iDao = db.itemDao()
        refreshPrefs = RefreshPrefs(this)

        setContent {
            GlanceTheme {
                //null means "All", otherwise the id of the source to show
                var selectedSourceId by rememberSaveable { mutableStateOf<Long?>(null) }
                //null means the list is showing, otherwise the id of the item being read
                var openItemId by rememberSaveable { mutableStateOf<Long?>(null) }

                //a new Flow is built whenever the selection changes
                val items by remember(selectedSourceId) { iDao.observeFeed(selectedSourceId) }
                    .collectAsState(initial = emptyList())
                val sources by sDao.observeSources().collectAsState(initial = emptyList())
                val failedSources by sDao.observeFailedSources().collectAsState(initial = emptyList())
                val detail by remember(openItemId) {
                    openItemId?.let { iDao.observeItemDetail(it) } ?: flowOf(null)
                }.collectAsState(initial = null)

                //the source currently selected by its chip, or null when "All" is selected
                val selectedSource = sources.firstOrNull { it.id == selectedSourceId }
                var confirmingDelete by rememberSaveable { mutableStateOf(false) }

                //kept here so the list's scroll position survives opening an item and coming back
                val listState = rememberLazyListState()

                //state for the add-source bar
                var urlText by rememberSaveable { mutableStateOf("") }
                var addError by rememberSaveable { mutableStateOf<String?>(null) }
                var isAdding by remember { mutableStateOf(false) }

                //system back closes the detail view instead of leaving the app
                BackHandler(enabled = openItemId != null) {
                    openItemId = null
                }

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    if (openItemId == null) {
                        Column(modifier = Modifier.padding(innerPadding)) {
                            AddSourceBar(
                                urlText = urlText,
                                onUrlChange = {
                                    urlText = it
                                    addError = null
                                },
                                errorMessage = addError,
                                isAdding = isAdding,
                                onAddClicked = {
                                    lifecycleScope.launch {
                                        isAdding = true
                                        try {
                                            val error = addSource(urlText.trim())
                                            if (error == null) {
                                                urlText = ""
                                            } else {
                                                addError = error
                                            }
                                        } finally {
                                            //runs even if addSource throws, so the button can't get stuck
                                            isAdding = false
                                        }
                                    }
                                }
                            )
                            FailedSourcesNotice(
                                failedSources = failedSources,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            SourceChips(
                                sources = sources,
                                selectedSourceId = selectedSourceId,
                                onSelected = { selectedSourceId = it },
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            if (selectedSource != null) {
                                TextButton(
                                    onClick = { confirmingDelete = true },
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                ) {
                                    Text("Remove ${selectedSource.name ?: "this source"}")
                                }
                            }
                            FeedList(
                                itemList = items,
                                listState = listState,
                                onItemClicked = { openItemId = it.id },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        ItemDetailScreen(
                            detail = detail,
                            onBack = { openItemId = null },
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }

                if (confirmingDelete && selectedSource != null) {
                    AlertDialog(
                        onDismissRequest = { confirmingDelete = false },
                        title = { Text("Remove source?") },
                        text = {
                            Text("This removes ${selectedSource.name ?: "this source"} and all of its stored items.")
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                confirmingDelete = false
                                //back to "All" first, so the list never points at a deleted source
                                selectedSourceId = null
                                lifecycleScope.launch { sDao.deleteSource(selectedSource) }
                            }) {
                                Text("Remove")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmingDelete = false }) {
                                Text("Cancel")
                            }
                        }
                    )
                }
            }
        }
    }

    //runs after onCreate on a fresh start, and again each time the app returns to the foreground
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            refreshIfNeeded()
        }
    }

    private suspend fun refreshIfNeeded() {
        if (isRefreshing) {
            Log.d("Refresh", "Skipping refresh, one is already running")
            return
        }

        val now = Instant.now().epochSecond
        val lastRefreshed = refreshPrefs.getLastRefreshed()

        if (!shouldRefresh(lastRefreshed, now)) {
            Log.d("Refresh", "Skipping refresh, last refreshed ${now - lastRefreshed}s ago")
            return
        }

        Log.d("Refresh", "Refreshing, last refreshed: $lastRefreshed (0 = never)")
        isRefreshing = true
        try {
            refresh(now)
        } finally {
            //runs even if refresh throws, so the flag can't get stuck on
            isRefreshing = false
        }
    }

    private suspend fun refresh(now: Long) {
        val cutoff = retentionCutoff()

        var anySucceeded = false
        val failedIds = mutableListOf<Long>()

        for (source in sDao.querySources()) {
            val url = source.url ?: continue

            //one try/catch per source, so a broken feed doesn't stop the others
            try {
                val rssChannel = RssParser().getRssChannel(url)

                val fetched = rssChannel.items
                    .mapNotNull { ItemMapper(it, source.id) }
                    .filter { it.publishedDate >= cutoff }
                val results = iDao.insertItems(fetched)
                val skipped = results.count { it == -1L }
                Log.d("DB", "${source.name}: fetched ${rssChannel.items.size}, inserted ${fetched.size - skipped}, skipped $skipped duplicates")

                sDao.setFetchFailed(source.id, false)
                anySucceeded = true
            } catch (e: CancellationException) {
                //the screen was rotated or closed mid-refresh. That isn't the feed's fault.
                throw e
            } catch (e: Exception) {
                Log.w("RSS", "Fetch failed for $url", e)
                failedIds.add(source.id)
            }
        }

        //if nothing succeeded, we're probably offline, so don't blame the feeds
        if (anySucceeded) {
            for (id in failedIds) {
                sDao.setFetchFailed(id, true)
            }
            refreshPrefs.setLastRefreshed(now)
        }

        //outside the loop, so old items still age out when offline
        val deleted = iDao.deleteItemsOlderThan(cutoff)
        Log.d("DB", "Deleted $deleted items older than 30 days")
    }

    //returns an error message to show, or null if the source was added
    private suspend fun addSource(url: String): String? {
        val channel = tryFetchFeed(url)
            ?: return "Invalid URL, or the feed couldn't be loaded."

        val name = channel.title?.takeIf { it.isNotBlank() } ?: url
        val rowId = sDao.insertSource(Source(url = url, name = name, dateAdded = System.currentTimeMillis()))
        if (rowId == -1L) {
            //the unique index on url ignored the insert, so it's already there
            return "That source is already added."
        }

        val cutoff = retentionCutoff()
        val fetched = channel.items
            .mapNotNull { ItemMapper(it, rowId) }
            .filter { it.publishedDate >= cutoff }
        iDao.insertItems(fetched)
        Log.d("AddSource", "Added '$name' with ${fetched.size} items")
        return null
    }
}

private val rowDateFormat = DateTimeFormatter.ofPattern("MMM d, h:mm a")

private fun formatDate(epochSeconds: Long): String =
    Instant.ofEpochSecond(epochSeconds)
        .atZone(ZoneId.systemDefault())
        .format(rowDateFormat)

@Composable
fun AddSourceBar(
    urlText: String,
    onUrlChange: (String) -> Unit,
    errorMessage: String?,
    isAdding: Boolean,
    onAddClicked: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = urlText,
                onValueChange = onUrlChange,
                label = { Text("Feed URL") },
                singleLine = true,
                isError = errorMessage != null,
                enabled = !isAdding,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(onClick = onAddClicked, enabled = !isAdding) {
                Text(if (isAdding) "Checking…" else "Add")
            }
        }
        if (errorMessage != null) {
            Text(
                text = errorMessage,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
fun FailedSourcesNotice(failedSources: List<Source>, modifier: Modifier = Modifier) {
    if (failedSources.isNotEmpty()) {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            )
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "These feeds couldn't be updated",
                    style = MaterialTheme.typography.titleSmall
                )
                for (source in failedSources) {
                    Text(
                        text = "• ${source.name ?: source.url ?: "Unnamed"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
fun SourceChips(
    sources: List<Source>,
    selectedSourceId: Long?,
    onSelected: (Long?) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "all") {
            FilterChip(
                selected = selectedSourceId == null,
                onClick = { onSelected(null) },
                label = { Text("All") }
            )
        }
        items(sources, key = { it.id }) { source ->
            FilterChip(
                selected = source.id == selectedSourceId,
                onClick = { onSelected(source.id) },
                label = { Text(source.name ?: source.url ?: "Unnamed") }
            )
        }
    }
}

@Composable
fun FeedList(
    itemList: List<ItemWithSource>,
    listState: LazyListState,
    onItemClicked: (ItemWithSource) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(state = listState, modifier = modifier) {
        items(itemList, key = { it.id }) { item ->
            FeedRow(item, onClick = { onItemClicked(item) })
        }
    }
}

@Composable
fun FeedRow(item: ItemWithSource, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(text = item.title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = "${item.sourceName ?: "Unknown source"} · ${formatDate(item.publishedDate)}",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
fun ItemDetailScreen(detail: ItemDetail?, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current

    Column(modifier = modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text("Back")
        }

        //null briefly while loading, or if the item was cleaned up while open
        if (detail != null) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(text = detail.title, style = MaterialTheme.typography.headlineSmall)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${detail.sourceName ?: "Unknown source"} · ${formatDate(detail.publishedDate)}",
                    style = MaterialTheme.typography.bodySmall
                )

                //the mapper stores "Not listed" when a feed has no author
                val author = detail.author?.takeIf { it.isNotBlank() && it != "Not listed" }
                if (author != null) {
                    Text(text = "By $author", style = MaterialTheme.typography.bodySmall)
                }

                Spacer(modifier = Modifier.height(16.dp))

                val description = detail.description
                if (!description.isNullOrBlank()) {
                    Text(
                        text = AnnotatedString.fromHtml(description),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }

                val link = detail.link
                if (link != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = { uriHandler.openUri(link) }) {
                        Text("Open article")
                    }
                }
            }
        }
    }
}