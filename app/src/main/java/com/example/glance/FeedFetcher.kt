package com.example.glance

import android.util.Log
import com.prof18.rssparser.RssParser
import com.prof18.rssparser.model.RssChannel

//returns the parsed feed, or null if the url isn't a working feed
suspend fun tryFetchFeed(url: String): RssChannel? {
    if (!url.startsWith("https://", ignoreCase = true) &&
        !url.startsWith("http://", ignoreCase = true)
    ) {
        Log.d("AddSource", "Rejected, not an http(s) url: '$url'")
        return null
    }

    return try {
        val channel = RssParser().getRssChannel(url)
        if (channel.title == null && channel.items.isEmpty()) {
            Log.d("AddSource", "Rejected, parsed but has no feed content: $url")
            null
        } else {
            channel
        }
    } catch (e: Exception) {
        Log.w("AddSource", "Rejected, fetch or parse failed: $url", e)
        null
    }
}