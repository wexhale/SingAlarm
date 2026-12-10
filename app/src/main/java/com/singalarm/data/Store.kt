package com.singalarm.data

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.io.Serializable
import java.time.LocalDate
import java.util.UUID

@Entity
data class Alarm(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hour: Int = 7, val minute: Int = 0, val enabled: Boolean = true,
    val repeat: String = "仅一次", val weekdays: Int = 31, val interval: Int = 2,
    val anchorDay: Long = LocalDate.now().toEpochDay(), val skipAt: Long = 0,
    val label: String = "", val ringUri: String = "", val vibration: Boolean = true,
    val singing: Boolean = false, val targetSeconds: Int = 10, val durationSeconds: Int = 300,
    val snoozeSeconds: Int = 300, val snoozeCount: Int = 3, val revision: Long = 1,
    @ColumnInfo(defaultValue = "0") val pendingPermission: Boolean = false
) : Serializable {
    companion object {
        private const val serialVersionUID = 9202956141312234951L
    }
}

@Entity
data class Track(@PrimaryKey val uri: String, val name: String, val status: String, val detail: String = "",
                 @ColumnInfo(defaultValue = "''") val artist: String = "",
                 @ColumnInfo(defaultValue = "0") val durationMs: Long = 0,
                 @ColumnInfo(defaultValue = "''") val sourceUri: String = "",
                 @ColumnInfo(defaultValue = "0") val clipStartMs: Long = 0,
                 @ColumnInfo(defaultValue = "0") val clipEndMs: Long = 0) {
    val isClip: Boolean get() = sourceUri.isNotBlank()
}

@Entity
data class LibraryAnalysis(@PrimaryKey val uri: String)

@Dao
interface AlarmDao {
    @Query("SELECT * FROM PendingRingtone WHERE alarmId=:id") suspend fun pendingRingtone(id: Long): PendingRingtone?
    @Query("SELECT * FROM PendingRingtone") suspend fun pendingRingtones(): List<PendingRingtone>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPending(request: PendingRingtone)
    @Query("DELETE FROM PendingRingtone WHERE alarmId=:id") suspend fun clearPending(id: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun markSync(mark: ScheduleSync)
    @Query("DELETE FROM ScheduleSync WHERE alarmId=:id AND revision<=:revision")
    suspend fun clearSynced(id: Long, revision: Long)
    @Query("SELECT * FROM Track WHERE uri=:uri") suspend fun track(uri: String): Track?
    @Query("SELECT uri FROM LibraryAnalysis") suspend fun libraryRequests(): List<String>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun requestLibrary(request: LibraryAnalysis)
    @Query("DELETE FROM LibraryAnalysis WHERE uri=:uri") suspend fun clearLibrary(uri: String)
    @Query("SELECT * FROM Alarm ORDER BY hour, minute, id") fun observeAlarms(): Flow<List<Alarm>>
    @Query("SELECT * FROM Alarm") suspend fun alarms(): List<Alarm>
    @Query("SELECT * FROM Alarm WHERE id=:id") suspend fun alarm(id: Long): Alarm?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAlarm(alarm: Alarm): Long
    @Query("DELETE FROM Alarm WHERE id=:id") suspend fun deleteAlarm(id: Long)
    @Query("UPDATE Alarm SET vibration=:enabled, revision=revision+1")
    suspend fun updateAllVibration(enabled: Boolean)
    @Query("UPDATE Alarm SET label=:replacement, revision=revision+1 WHERE label=:old")
    suspend fun renameLabel(old: String, replacement: String)
    @Query("SELECT * FROM Alarm WHERE label=:label")
    suspend fun withLabel(label: String): List<Alarm>
    @Query("SELECT * FROM Track ORDER BY name") fun tracks(): Flow<List<Track>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addTrack(track: Track): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTrack(track: Track)
    @Query("DELETE FROM Track WHERE uri=:uri") suspend fun deleteTrack(uri: String)
    @Query("UPDATE Track SET name=:name WHERE uri=:uri") suspend fun renameTrack(uri: String, name: String)
    @Query("SELECT * FROM Track WHERE sourceUri=:sourceUri") suspend fun clipsForSource(sourceUri: String): List<Track>
}

@Database(entities = [Alarm::class, Track::class, PendingRingtone::class, ScheduleSync::class, LibraryAnalysis::class],
    version = 5, exportSchema = true)
abstract class Store : RoomDatabase() {
    abstract fun dao(): AlarmDao
    companion object {
        @Volatile private var instance: Store? = null
        private val trackMetadata = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Track ADD COLUMN artist TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE Track ADD COLUMN durationMs INTEGER NOT NULL DEFAULT 0")
            }
        }
        private val permissionState = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Alarm ADD COLUMN pendingPermission INTEGER NOT NULL DEFAULT 0")
            }
        }
        internal val ringtoneRequests = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE PendingRingtone (alarmId INTEGER NOT NULL PRIMARY KEY, requestId TEXT NOT NULL, targetUri TEXT NOT NULL, previousUri TEXT NOT NULL)")
                db.execSQL("CREATE TABLE ScheduleSync (alarmId INTEGER NOT NULL PRIMARY KEY, revision INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE LibraryAnalysis (uri TEXT NOT NULL PRIMARY KEY)")
                db.execSQL("INSERT INTO LibraryAnalysis SELECT uri FROM Track WHERE status IN ('等待分析', '分析中')")
            }
        }
        internal val clipMetadata = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Track ADD COLUMN sourceUri TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE Track ADD COLUMN clipStartMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE Track ADD COLUMN clipEndMs INTEGER NOT NULL DEFAULT 0")
            }
        }
        fun get(context: Context): Store {
            check(StorageEnvironment.isUserUnlockedSafe(context))
            return instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, Store::class.java, "singalarm.db")
                .addMigrations(trackMetadata, permissionState, ringtoneRequests, clipMetadata).build().also { instance = it }
            }
        }
    }
}

object StorageEnvironment {
    fun isUserUnlockedSafe(context: Context) =
        context.getSystemService(UserManager::class.java)?.isUserUnlocked == true
}

object Prefs {
    fun clipsDir(context: Context) = File(context.filesDir, "clips")

    fun clipFile(context: Context, clipId: String): File {
        require(UUID.fromString(clipId).toString() == clipId)
        return File(clipsDir(context), "$clipId.m4a")
    }

    fun clipFileForUri(context: Context, uri: String): File? = privateClipFile(clipsDir(context), uri)

    private val mirrorListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in setOf("minimum", "pitch")) mirrorContext?.let(::mirrorSettings)
    }
    @Volatile private var mirrorContext: Context? = null
    fun dpSettings(context: Context) = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("singalarm_dp_settings", Context.MODE_PRIVATE)

    fun mirrorSettings(context: Context) {
        if (!StorageEnvironment.isUserUnlockedSafe(context)) return
        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        dpSettings(context).edit()
            .putInt("minimum", settings.getInt("minimum", 20))
            .putInt("pitch", settings.getInt("pitch", 10))
            .apply()
    }

    fun readDpInt(context: Context, key: String, defaultValue: Int): Int =
        dpSettings(context).getInt(key, defaultValue)

    fun shared(context: Context): SharedPreferences {
        if (!StorageEnvironment.isUserUnlockedSafe(context)) return dpSettings(context)
        mirrorContext = context.applicationContext
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE).also {
            it.registerOnSharedPreferenceChangeListener(mirrorListener)
        }
    }
    fun template(context: Context, ringUri: String): File {
        check(StorageEnvironment.isUserUnlockedSafe(context))
        return File(context.filesDir, "templates/${UUID.nameUUIDFromBytes(ringUri.toByteArray())}.sat")
    }
}

internal fun privateClipFile(directory: File, uri: String): File? = runCatching {
    val file = File(java.net.URI(uri))
    val root = directory.canonicalFile
    file.canonicalFile.takeIf {
        file.parentFile == directory && it == File(root, file.name) && it.extension == "m4a"
    }
}.getOrNull()
