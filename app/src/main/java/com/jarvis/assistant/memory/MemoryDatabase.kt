package com.jarvis.assistant.memory

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "memories", indices = [Index("kind"), Index("updatedAt"), Index("syncState"), Index("sourceDeviceId"), Index("eventAt")])
data class StoredMemory(
    @PrimaryKey val id: String,
    val kind: String,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: Int = 0,
    val deletedAt: Long? = null,
    val sourceDeviceId: String = "",
    val sourceDeviceLabel: String = "Unknown device",
    val eventAt: Long? = null,
    val locationLabel: String? = null,
    val importance: Int = 0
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
    @Query("SELECT * FROM memories WHERE deletedAt IS NULL AND kind IN ('SHORT_TERM','OPERATIONAL') AND createdAt>=:since ORDER BY createdAt DESC LIMIT :limit")
    suspend fun dailyCandidates(since: Long, limit: Int): List<StoredMemory>
    @Query("DELETE FROM memories WHERE kind='SHORT_TERM' AND syncState=0 AND createdAt<:before")
    suspend fun pruneSyncedShortTerm(before: Long): Int
    @Query("DELETE FROM memories WHERE kind='OPERATIONAL' AND syncState=0 AND createdAt<:before")
    suspend fun pruneSyncedOperational(before: Long): Int
}

@Database(entities = [StoredMemory::class], version = 2, exportSchema = true)
abstract class MemoryDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    companion object {
        @Volatile private var instance: MemoryDatabase? = null
        fun get(context: Context): MemoryDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, MemoryDatabase::class.java, "jarvis-memory.db")
                .addMigrations(object : Migration(1, 2) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE memories ADD COLUMN sourceDeviceId TEXT NOT NULL DEFAULT ''")
                        db.execSQL("ALTER TABLE memories ADD COLUMN sourceDeviceLabel TEXT NOT NULL DEFAULT 'Unknown device'")
                        db.execSQL("ALTER TABLE memories ADD COLUMN eventAt INTEGER")
                        db.execSQL("ALTER TABLE memories ADD COLUMN locationLabel TEXT")
                        db.execSQL("ALTER TABLE memories ADD COLUMN importance INTEGER NOT NULL DEFAULT 0")
                        db.execSQL("CREATE INDEX IF NOT EXISTS index_memories_sourceDeviceId ON memories(sourceDeviceId)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS index_memories_eventAt ON memories(eventAt)")
                    }
                })
                .build().also { instance = it }
        }
    }
}
