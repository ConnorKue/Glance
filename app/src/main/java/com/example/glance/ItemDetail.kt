package com.example.glance

data class ItemDetail(
    val id: Long,
    val title: String,
    val author: String?,
    val link: String?,
    val publishedDate: Long,
    val description: String?,
    val sourceName: String?
)