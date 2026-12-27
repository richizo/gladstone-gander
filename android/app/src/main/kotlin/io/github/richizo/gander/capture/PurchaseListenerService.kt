package io.github.richizo.gander.capture

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.provider.Telephony
import io.github.richizo.gander.data.AppDatabase
import io.github.richizo.gander.data.Settings
import io.github.richizo.gander.send.enqueue
import io.github.richizo.gander.send.scheduleSend
import java.util.concurrent.Executors

private val chatApps = setOf(
    "com.whatsapp",
    "com.whatsapp.w4b",
    "org.telegram.messenger",
    "org.thoughtcrime.securesms",
)

class PurchaseListenerService : NotificationListenerService() {
    // uma thread só: a checagem de reentrega depende da ordem de chegada
    private val executor = Executors.newSingleThreadExecutor()

    override fun onListenerConnected() {
        Settings(this).lastConnected = System.currentTimeMillis()
        // reconectar não recaptura o que foi apagado nem reconta descartes já contados
        val deletedAt = Settings(this).deletedAt
        // o que ficou na fila antes de reiniciar o celular volta a ser agendado aqui
        executor.execute { scheduleSend(this) }
        activeNotifications?.filter { it.postTime > deletedAt }?.forEach { handle(it, countDiscards = false) }
    }

    override fun onListenerDisconnected() {
        requestRebind(ComponentName(this, PurchaseListenerService::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn, countDiscards = true)

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    private fun handle(sbn: StatusBarNotification, countDiscards: Boolean) {
        if (sbn.packageName == packageName) return
        val notice = sbn.toNotice()
        val allowed = Settings(this).allowedApps
        executor.execute {
            val database = AppDatabase.get(this)
            val dao = database.dao()
            when (val decision = decide(notice, allowed)) {
                Decision.Accept -> {
                    database.runInTransaction { dao.record(notice)?.let { enqueue(this, it, notice) } }
                    scheduleSend(this)
                }
                is Decision.Discard -> if (countDiscards) dao.count(notice.packageName, decision.reason)
                Decision.Ignore -> Unit
            }
        }
    }

    private fun StatusBarNotification.toNotice(): Notice {
        val extras = notification.extras
        fun read(name: String) = extras.getCharSequence(name)?.toString().orEmpty()
        return Notice(
            packageName = packageName,
            key = key,
            title = read(Notification.EXTRA_TITLE).ifEmpty { read(Notification.EXTRA_TITLE_BIG) },
            text = read(Notification.EXTRA_TEXT),
            bigText = read(Notification.EXTRA_BIG_TEXT),
            lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty(),
            isMessage = packageName in chatApps ||
                packageName == Telephony.Sms.getDefaultSmsPackage(this@PurchaseListenerService) ||
                notification.category == Notification.CATEGORY_MESSAGE ||
                extras.containsKey(Notification.EXTRA_MESSAGES),
            isGroupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            postedAt = postTime,
            whenAt = notification.`when`,
        )
    }
}
