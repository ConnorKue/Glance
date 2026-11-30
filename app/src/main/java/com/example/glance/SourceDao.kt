package com.example.glance
import androidx.room3.Dao
import androidx.room3.Delete
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.OnConflictStrategy
import kotlinx.coroutines.flow.Flow

@Dao
interface SourceDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSource(source: Source): Long

    @Query("SELECT * FROM Source")
    suspend fun querySources(): List<Source>

    @Query("SELECT id FROM Source WHERE url = :url")
    suspend fun getSourceIdByUrl(url: String): Long?

    @Delete
    suspend fun deleteSource(source: Source): Int

    @Query("SELECT * FROM Source ORDER BY name COLLATE NOCASE")
    fun observeSources(): Flow<List<Source>>

    @Query("UPDATE Source SET lastFetchFailed = :failed WHERE id = :sourceId")
    suspend fun setFetchFailed(sourceId: Long, failed: Boolean)

    @Query("SELECT * FROM Source WHERE lastFetchFailed = 1 ORDER BY name COLLATE NOCASE")
    fun observeFailedSources(): Flow<List<Source>>
}