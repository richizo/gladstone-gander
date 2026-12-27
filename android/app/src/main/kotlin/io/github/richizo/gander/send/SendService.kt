package io.github.richizo.gander.send

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import io.github.richizo.gander.bank.read
import io.github.richizo.gander.capture.Notice
import io.github.richizo.gander.data.AppDatabase
import io.github.richizo.gander.data.SendStatus
import io.github.richizo.gander.data.Settings
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

private const val JOB_ID = 1
private const val FIRST_RETRY_MS = 30_000L
private const val TIMEOUT_MS = 15_000

/** Sem servidor configurado nada entra na fila: o envio é opcional e vem desligado. */
fun enqueue(context: Context, captureId: Long, notice: Notice) {
    if (endpoint(Settings(context).serverUrl) == null) return
    val event = read(notice) ?: return
    AppDatabase.get(context).dao().enqueue(captureId, UUID.randomUUID().toString(), System.currentTimeMillis()) { id ->
        eventJson(id, event)
    }
    scheduleSend(context)
}

fun scheduleSend(context: Context) {
    if (endpoint(Settings(context).serverUrl) == null) return
    val job = JobInfo.Builder(JOB_ID, ComponentName(context, SendService::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setBackoffCriteria(FIRST_RETRY_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
        .build()
    context.getSystemService(JobScheduler::class.java).schedule(job)
}

class SendService : JobService() {
    private val executor = Executors.newSingleThreadExecutor()

    override fun onStartJob(params: JobParameters): Boolean {
        executor.execute {
            val again = runCatching { drain() }.getOrDefault(true)
            jobFinished(params, again)
        }
        return true
    }

    // reenviar é inofensivo: o servidor reconhece o mesmo id
    override fun onStopJob(params: JobParameters) = true

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    /** Devolve true quando sobrou algo para tentar depois. */
    private fun drain(): Boolean {
        val settings = Settings(this)
        val url = endpoint(settings.serverUrl) ?: return false
        val dao = AppDatabase.get(this).dao()
        for (item in dao.pending()) {
            val result = outcome(post(url, item.body, settings))
            settings.unauthorized = result == Outcome.UNAUTHORIZED
            when (result) {
                Outcome.SENT -> dao.mark(item.eventId, SendStatus.SENT)
                Outcome.REJECTED -> dao.mark(item.eventId, SendStatus.REJECTED)
                Outcome.UNAUTHORIZED, Outcome.RETRY -> return true
            }
        }
        return false
    }

    private fun post(url: URL, event: String, settings: Settings): Int {
        // cifra pedida e sem chave válida falha aqui: nunca cai para o envio aberto
        val body = if (settings.encrypt) encrypt(event, settings.serverKey) else event
        val encryption = if (settings.encrypt) ENCRYPTION else ""
        val timestamp = System.currentTimeMillis()
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            // um redirecionamento levaria o token para outro endereço
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Authorization", "Bearer ${DeviceKeys.token(settings)}")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("X-Gander-Timestamp", timestamp.toString())
            val message = signingMessage(url, timestamp, encryption, body)
            connection.setRequestProperty("X-Gander-Signature", DeviceKeys.sign(message))
            if (encryption.isNotEmpty()) connection.setRequestProperty("X-Gander-Encryption", encryption)
            connection.outputStream.use { it.write(body.toByteArray()) }
            return connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
