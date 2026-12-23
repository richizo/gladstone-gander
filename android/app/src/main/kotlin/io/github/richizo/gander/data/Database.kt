package io.github.richizo.gander.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import io.github.richizo.gander.capture.Notice
import io.github.richizo.gander.capture.Reason
import io.github.richizo.gander.capture.Match
import io.github.richizo.gander.capture.match
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "capture", indices = [Index("packageName", "sbnKey")])
data class CaptureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val sbnKey: String,
    val title: String,
    val text: String,
    val bigText: String,
    val lines: String,
    val postedAt: Long,
    val whenAt: Long,
) {
    fun toNotice() = Notice(
        packageName = packageName,
        key = sbnKey,
        title = title,
        text = text,
        bigText = bigText,
        lines = lines.split('\n').filter { it.isNotEmpty() },
        postedAt = postedAt,
        whenAt = whenAt,
    )
}

/** Contagem sem texto, para uma compra descartada por engano não sumir em silêncio. */
@Entity(tableName = "discard", primaryKeys = ["packageName", "reason"])
data class DiscardEntity(val packageName: String, val reason: Reason, val total: Int)

@Dao
abstract class CaptureDao {
    @Query("SELECT * FROM capture ORDER BY postedAt DESC")
    abstract fun captures(): Flow<List<CaptureEntity>>

    @Query("SELECT * FROM discard ORDER BY total DESC")
    abstract fun discards(): Flow<List<DiscardEntity>>

    @Query("SELECT * FROM capture WHERE packageName = :packageName AND sbnKey = :sbnKey")
    protected abstract fun sameKey(packageName: String, sbnKey: String): List<CaptureEntity>

    @Insert
    protected abstract fun insert(capture: CaptureEntity)

    @Update
    protected abstract fun update(capture: CaptureEntity)

    @Transaction
    open fun record(notice: Notice) {
        val matches = sameKey(notice.packageName, notice.key).map { it to match(it.toNotice(), notice) }
        if (matches.any { it.second == Match.SAME }) return
        val outdated = matches.firstOrNull { it.second == Match.UPDATE }?.first
        val capture = CaptureEntity(
            id = outdated?.id ?: 0,
            packageName = notice.packageName,
            sbnKey = notice.key,
            title = notice.title,
            text = notice.text,
            bigText = notice.bigText,
            lines = notice.lines.joinToString("\n"),
            postedAt = outdated?.postedAt ?: notice.postedAt,
            whenAt = notice.whenAt,
        )
        if (outdated == null) insert(capture) else update(capture)
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract fun create(discard: DiscardEntity)

    @Query("UPDATE discard SET total = total + 1 WHERE packageName = :packageName AND reason = :reason")
    protected abstract fun increment(packageName: String, reason: Reason)

    @Transaction
    open fun count(packageName: String, reason: Reason) {
        create(DiscardEntity(packageName, reason, 0))
        increment(packageName, reason)
    }

    @Query("DELETE FROM capture")
    protected abstract fun deleteCaptures()

    @Query("DELETE FROM discard")
    protected abstract fun deleteDiscards()

    @Transaction
    open fun deleteAll() {
        deleteCaptures()
        deleteDiscards()
    }
}

@Database(entities = [CaptureEntity::class, DiscardEntity::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): CaptureDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "gander.db")
                .build()
                .also { instance = it }
        }
    }
}
