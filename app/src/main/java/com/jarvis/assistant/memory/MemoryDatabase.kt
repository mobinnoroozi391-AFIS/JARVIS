package com.jarvis.assistant.memory

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "memories", indices = [Index("kind"), Index("updatedAt"), Index("syncState")])
data class StoredMemory(
    @PrimaryKey val id: String,
    val kind: String,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: Int = 0,
    val deletedAt: Long? = null
)

@Dao
interface MemoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(item: StoredMemory)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(items: List<StoredMemory>)
    @Query("SELECT * FROM memories WHERE deletedAt IS NULL ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<StoredMemory>>
    @Query("SELECT * FROM memories WHERE deletedAt IS NULL AND (:kind IS NULL OR kind=:kind) ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun find(kind: String?, limit: Int): List<StoredMemory>
    @Query("SELECT * FROM memories WHERE deletedAt IS NULL AND lower(text)=lower(:text) LIMIT 1")
    suspend fun findExact(text: String): StoredMemory?
    @Query("SELECT * FROM memories WHERE syncState!=0 ORDER BY updatedAt ASC LIMIT :limit")
    suspend fun pending(limit: Int = 100): List<StoredMemory>
    @Query("UPDATE memories SET syncState=0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)
    @Query("SELECT * FROM memories WHERE id=:id LIMIT 1")
    suspend fun getById(id: String): StoredMemory?
    @Query("SELECT COUNT(*) FROM memories WHERE deletedAt IS NULL")
    suspend fun count(): Int
}

@Database(entities = [StoredMemory::class], version = 1, exportSchema = true)
abstract class MemoryDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    companion object {
        @Volatile private var instance: MemoryDatabase? = null
        fun get(context: Context): MemoryDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, MemoryDatabase::class.java, "jarvis-memory.db")
                .build().also { instance = it }
        }
    }
}
