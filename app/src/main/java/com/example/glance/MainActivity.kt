package com.example.glance

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.example.glance.ui.theme.GlanceTheme
import com.prof18.rssparser.RssParser
import kotlinx.coroutines.launch

import java.time.Instant
import java.time.temporal.ChronoUnit

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.time.format.DateTimeFormatter


import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment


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
                //recollects automatically whenever the Item table changes
                val items by iDao.observeFeed().collectAsState(initial = emptyList())

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Column(modifier = Modifier.padding(innerPadding)) {
                        AddSourceBar(onAddClicked = { url ->
                            lifecycleScope.launch {
                                val channel = tryFetchFeed(url)
                                if (channel != null) {
                                    Log.d("AddSource", "Valid feed: '${channel.title}' with ${channel.items.size} items")
                                } else {
                                    Log.d("AddSource", "Invalid feed: '$url'")
                                }
                            }
                        })
                        FeedList(items, modifier = Modifier.weight(1f))
                    }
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
        //temp: seeds two sources until the add-source UI exists
        seedSources()

        //Anything published before this is too old to keep
        val cutoff = Instant.now().minus(30, ChronoUnit.DAYS).epochSecond

        var anySucceeded = false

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

                anySucceeded = true
            } catch (e: Exception) {
                Log.w("RSS", "Fetch failed for $url", e)
            }
        }

        //a refresh where every source failed doesn't reset the clock
        if (anySucceeded) {
            refreshPrefs.setLastRefreshed(now)
        }

        //outside the loop, so old items still age out when offline
        val deleted = iDao.deleteItemsOlderThan(cutoff)
        Log.d("DB", "Deleted $deleted items older than 30 days")
    }

    //temp: delete this function and its call once sources come from the UI
    private suspend fun seedSources() {
        val added = System.currentTimeMillis()
        sDao.insertSource(Source(url = "https://feeds.bbci.co.uk/news/rss.xml", name = "bbc", dateAdded = added))
        sDao.insertSource(Source(url = "https://feeds.npr.org/1001/rss.xml", name = "npr", dateAdded = added))
    }
}

private val rowDateFormat = DateTimeFormatter.ofPattern("MMM d, h:mm a")

private fun formatDate(epochSeconds: Long): String =
    Instant.ofEpochSecond(epochSeconds)
        .atZone(ZoneId.systemDefault())
        .format(rowDateFormat)

@Composable
fun FeedList(itemList: List<ItemWithSource>, modifier: Modifier = Modifier) {
    LazyColumn(modifier = modifier) {
        items(itemList, key = { it.id }) { item ->
            FeedRow(item)
        }
    }
}

@Composable
fun FeedRow(item: ItemWithSource) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(text = item.title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = "${item.sourceName ?: "Unknown source"} · ${formatDate(item.publishedDate)}",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
fun AddSourceBar(onAddClicked: (String) -> Unit, modifier: Modifier = Modifier) {
    var urlText by rememberSaveable { mutableStateOf("") }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = urlText,
            onValueChange = { urlText = it },
            label = { Text("Feed URL") },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Button(onClick = { onAddClicked(urlText.trim()) }) {
            Text("Add")
        }
    }
}