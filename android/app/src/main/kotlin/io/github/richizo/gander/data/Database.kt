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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

enum class SendStatus { PENDING, SENT, REJECTED }

/** Fila de envio: guarda só o JSON dos campos lidos, nunca o texto do aviso. */
@Entity(tableName = "outbox", indices = [Index("captureId", unique = true)])
data class OutboxEntity(
    @PrimaryKey val eventId: String,
    val captureId: Long,
    val body: String,
    val status: SendStatus,
    val createdAt: Long,
)

data class SendCount(val status: SendStatus, val total: Int)

@Dao
abstract class CaptureDao {
    @Query("SELECT * FROM capture ORDER BY postedAt DESC")
    abstract fun captures(): Flow<List<CaptureEntity>>

    @Query("SELECT * FROM discard ORDER BY total DESC")
    abstract fun discards(): Flow<List<DiscardEntity>>

    @Query("SELECT * FROM capture WHERE packageName = :packageName AND sbnKey = :sbnKey")
    protected abstract fun sameKey(packageName: String, sbnKey: String): List<CaptureEntity>

    @Insert
    protected abstract fun insert(capture: CaptureEntity): Long

    @Update
    protected abstract fun update(capture: CaptureEntity)

    /** Devolve o id do que mudou, ou null quando o aviso é repetido. */
    @Transaction
    open fun record(notice: Notice): Long? {
        val matches = sameKey(notice.packageName, notice.key).map { it to match(it.toNotice(), notice) }
        if (matches.any { it.second == Match.SAME }) return null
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
        if (outdated == null) return insert(capture)
        update(capture)
        return outdated.id
    }

    @Query("SELECT * FROM outbox WHERE captureId = :captureId")
    protected abstract fun queued(captureId: Long): OutboxEntity?

    @Insert
    protected abstract fun insert(item: OutboxEntity)

    @Update
    protected abstract fun update(item: OutboxEntity)

    /** Um envio por aviso: atualizar troca o conteúdo só enquanto não saiu, mantendo o id. */
    @Transaction
    open fun enqueue(captureId: Long, newId: String, now: Long, body: (eventId: String) -> String) {
        val existing = queued(captureId)
        if (existing == null) {
            insert(OutboxEntity(newId, captureId, body(newId), SendStatus.PENDING, now))
        } else if (existing.status == SendStatus.PENDING) {
            update(existing.copy(body = body(existing.eventId)))
        }
    }

    @Query("SELECT * FROM outbox WHERE status = 'PENDING' ORDER BY createdAt")
    abstract fun pending(): List<OutboxEntity>

    @Query("SELECT * FROM outbox WHERE eventId = :eventId AND status = 'PENDING'")
    abstract fun stillPending(eventId: String): OutboxEntity?

    /** Só marca se o conteúdo é o que foi enviado; o que já saiu não fica guardado no aparelho. */
    @Query(
        "UPDATE outbox SET status = :status, body = CASE WHEN :status = 'SENT' THEN '' ELSE body END " +
            "WHERE eventId = :eventId AND body = :body AND status = 'PENDING'",
    )
    abstract fun mark(eventId: String, body: String, status: SendStatus)

    @Query("DELETE FROM outbox WHERE status = 'PENDING'")
    abstract fun discardPending()

    @Query("SELECT COUNT(*) FROM outbox WHERE status = 'PENDING'")
    abstract fun pendingCount(): Int

    @Query("SELECT status, COUNT(*) AS total FROM outbox GROUP BY status")
    abstract fun sendCounts(): Flow<List<SendCount>>

    @Query("DELETE FROM outbox")
    protected abstract fun deleteOutbox()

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
        deleteOutbox()
    }
}

private val addOutbox = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `outbox` (`eventId` TEXT NOT NULL, `captureId` INTEGER NOT NULL, " +
                "`body` TEXT NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`eventId`))",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_outbox_captureId` ON `outbox` (`captureId`)")
    }
}

@Database(entities = [CaptureEntity::class, DiscardEntity::class, OutboxEntity::class], version = 2)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): CaptureDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "gander.db")
                .addMigrations(addOutbox)
                .build()
                .also { instance = it }
        }
    }
}
