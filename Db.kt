package com.respondo.app.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "events")
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val type: String,
    val sessionId: Long,
    val detail: String,
)

@Dao
interface EventDao {
    @Insert suspend fun insert(e: EventEntity)
    @Query("SELECT * FROM events ORDER BY ts DESC, id DESC LIMIT 500") fun observe(): Flow<List<EventEntity>>
    @Query("DELETE FROM events") suspend fun clear()
}

@Database(entities = [EventEntity::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() { abstract fun events(): EventDao }
