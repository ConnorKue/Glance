package com.example.glance

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Index

@Entity(indices = [Index(value = ["url"], unique = true)])
data class Source(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val url: String?,
    val name: String?,
    val dateAdded: Long,
    val lastFetchFailed: Boolean = false
)

