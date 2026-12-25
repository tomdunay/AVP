package com.avp.tv.data.db

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkProtocol
import com.avp.tv.data.model.NetworkServer
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val shareName: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun toModel(): NetworkServer = NetworkServer(
        id = id,
        name = name,
        protocol = NetworkProtocol.fromName(protocol),
        host = host,
        port = port,
        shareName = shareName,
        username = username,
        password = password,
        domain = domain
    )

    companion object {
        fun fromModel(server: NetworkServer): ServerEntity = ServerEntity(
            id = server.id,
            name = server.name,
            protocol = server.protocol.name,
            host = server.host,
            port = server.port,
            shareName = server.shareName,
            username = server.username,
            password = server.password,
            domain = server.domain
        )
    }
}

@Immutable
@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val alias: String,
    val serverId: Long,
    val path: String,
    val fullUri: String,
    val protocol: String,
    val isDirectory: Boolean = true,
    val sortOrder: Int = 0,
    val addedAtMs: Long = System.currentTimeMillis(),
    /** Last rename/reorder time (0 if never edited). */
    @ColumnInfo(defaultValue = "0") val updatedAtMs: Long = 0L
)

@Immutable
@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val serverId: Long,
    val parentPath: String,
    val positionMs: Long,
    val durationMs: Long,
    val lastPlayedMs: Long = System.currentTimeMillis(),
    val completed: Boolean = false
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

/** A live channel, as opposed to a folder, a file or a whole country. */
val FavoriteEntity.isChannel: Boolean
    get() = !isDirectory && serverId <= 0L && FileFormatUtils.isStreamUri(fullUri)

val FavoriteEntity.isCountry: Boolean get() = protocol == "IPTV_COUNTRY"

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(server: ServerEntity): Long

    @Query("DELETE FROM servers WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY sortOrder ASC, addedAtMs DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites ORDER BY sortOrder ASC, addedAtMs DESC")
    suspend fun getAll(): List<FavoriteEntity>

    @Query("SELECT * FROM favorites WHERE fullUri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): FavoriteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(favorite: FavoriteEntity): Long

    @Update
    suspend fun update(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM favorites WHERE fullUri = :uri")
    suspend fun deleteByUri(uri: String)
}

@Dao
interface WatchHistoryDao {
    @Query("SELECT * FROM watch_history ORDER BY lastPlayedMs DESC LIMIT 50")
    fun observeRecent(): Flow<List<WatchHistoryEntity>>

    /** Videos stopped partway. */
    @Query("SELECT * FROM watch_history WHERE durationMs > 0 AND completed = 0 AND positionMs > 5000 ORDER BY lastPlayedMs DESC LIMIT 20")
    fun observeUnfinished(): Flow<List<WatchHistoryEntity>>

    /** Live channels and other endless streams that were opened outside a saved server. */
    @Query("SELECT * FROM watch_history WHERE durationMs <= 0 AND serverId <= 0 ORDER BY lastPlayedMs DESC LIMIT 40")
    fun observeStreams(): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history ORDER BY lastPlayedMs DESC")
    suspend fun getAll(): List<WatchHistoryEntity>

    @Query("SELECT * FROM watch_history WHERE uri IN (:uris)")
    fun observeFiles(uris: List<String>): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history WHERE uri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): WatchHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: WatchHistoryEntity)

    /** Stores an entry as a live channel, which has no running time to resume. */
    @Query("UPDATE watch_history SET positionMs = 0, durationMs = 0, completed = 0 WHERE uri = :uri")
    suspend fun markLive(uri: String)

    @Query("DELETE FROM watch_history WHERE uri = :uri")
    suspend fun deleteByUri(uri: String)

    @Query("DELETE FROM watch_history")
    suspend fun clearAll()
}

@Database(
    entities = [ServerEntity::class, FavoriteEntity::class, WatchHistoryEntity::class],
    version = 2,
    exportSchema = true
)
abstract class AvpDatabase : RoomDatabase() {
    abstract fun serverDao(): ServerDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun watchHistoryDao(): WatchHistoryDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE favorites ADD COLUMN updatedAtMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile
        private var INSTANCE: AvpDatabase? = null

        fun getInstance(context: Context): AvpDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AvpDatabase::class.java,
                    "avp_database.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
        }
    }
}
