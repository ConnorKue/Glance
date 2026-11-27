package com.example.glance

//not a table, just the shape of the join query's result
data class ItemWithSource(
    val id: Long,
    val title: String,
    val publishedDate: Long,
    val sourceName: String?
)