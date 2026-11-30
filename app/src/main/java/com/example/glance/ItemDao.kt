package com.example.glance

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.OnConflictStrategy
import kotlinx.coroutines.flow.Flow
@Dao
interface ItemDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItems(items: List<Item>): List<Long>


    @Query("SELECT * FROM Item ORDER BY publishedDate DESC")
    fun observeItems(): Flow<List<Item>>

    @Query("DELETE FROM Item WHERE publishedDate < :cutoff")
    suspend fun deleteItemsOlderThan(cutoff: Long): Int

    @Query("""
    SELECT Item.id AS id,
           Item.title AS title,
           Item.publishedDate AS publishedDate,
           Source.name AS sourceName
    FROM Item
    JOIN Source ON Item.sourceId = Source.id
    WHERE :sourceId IS NULL OR Item.sourceId = :sourceId
    ORDER BY Item.publishedDate DESC
    """)
    fun observeFeed(sourceId: Long?): Flow<List<ItemWithSource>>

    @Query("""
    SELECT Item.id AS id,
           Item.title AS title,
           Item.author AS author,
           Item.link AS link,
           Item.publishedDate AS publishedDate,
           Item.description AS description,
           Source.name AS sourceName
    FROM Item
    JOIN Source ON Item.sourceId = Source.id
    WHERE Item.id = :itemId
""")
    fun observeItemDetail(itemId: Long): Flow<ItemDetail?>

}