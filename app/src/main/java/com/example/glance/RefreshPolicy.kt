package com.example.glance
import java.time.Instant
import java.time.temporal.ChronoUnit

const val REFRESH_INTERVAL_SECONDS = 15 * 60L



//items published before this (epoch seconds) are too old to keep
fun retentionCutoff(): Long = Instant.now().minus(30, ChronoUnit.DAYS).epochSecond
fun shouldRefresh(
    lastRefreshed: Long,
    now: Long,
    minIntervalSeconds: Long = REFRESH_INTERVAL_SECONDS
): Boolean {
    if (lastRefreshed == 0L) return true      //never refreshed
    if (lastRefreshed > now) return true      //stored time is in the future, clock was changed
    return now - lastRefreshed >= minIntervalSeconds
}