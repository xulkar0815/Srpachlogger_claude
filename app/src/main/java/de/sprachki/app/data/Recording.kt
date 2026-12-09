package de.sprachki.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.io.File

enum class ProcessingStatus { RECORDED, QUEUED, TRANSCRIBING, ANALYZING, DONE, ERROR }

@Entity(tableName = "recordings")
data class Recording(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val filePath: String,
    val createdAt: Long,
    val durationMs: Long,
    val inputLabel: String,
    val status: ProcessingStatus = ProcessingStatus.RECORDED,
    val statusMessage: String? = null,
    val transcript: String? = null,
    val analysis: String? = null,
    /** Ergebnis der Live-Auswertung während des Gesprächs (Markdown). */
    val liveNotes: String? = null,
)

class Converters {
    @TypeConverter
    fun fromStatus(status: ProcessingStatus): String = status.name

    @TypeConverter
    fun toStatus(value: String): ProcessingStatus = ProcessingStatus.valueOf(value)
}

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recordings ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<Recording>>

    @Query("SELECT * FROM recordings WHERE id = :id")
    fun observe(id: Long): Flow<Recording?>

    @Query("SELECT * FROM recordings WHERE id = :id")
    suspend fun get(id: Long): Recording?

    @Insert
    suspend fun insert(recording: Recording): Long

    @Update
    suspend fun update(recording: Recording)

    @Query("UPDATE recordings SET status = :status, statusMessage = :message WHERE id = :id")
    suspend fun setStatus(id: Long, status: ProcessingStatus, message: String?)

    @Query("DELETE FROM recordings WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(entities = [Recording::class], version = 2, exportSchema = false)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun recordingDao(): RecordingDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "sprachki.db")
                .addMigrations(MIGRATION_1_2)
                .build()

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recordings ADD COLUMN liveNotes TEXT")
            }
        }
    }
}

class RecordingRepository(private val dao: RecordingDao, filesDir: File) {
    val recordingsDir: File = File(filesDir, "recordings").apply { mkdirs() }

    fun observeAll() = dao.observeAll()
    fun observe(id: Long) = dao.observe(id)
    suspend fun get(id: Long) = dao.get(id)
    suspend fun insert(recording: Recording) = dao.insert(recording)
    suspend fun update(recording: Recording) = dao.update(recording)
    suspend fun setStatus(id: Long, status: ProcessingStatus, message: String? = null) =
        dao.setStatus(id, status, message)

    suspend fun delete(id: Long) {
        dao.get(id)?.let { File(it.filePath).delete() }
        dao.delete(id)
    }
}
