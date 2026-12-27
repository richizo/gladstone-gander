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
private const val RESPONSE_LIMIT = 1024

// um esvaziamento por vez: dois ao mesmo tempo mandariam versões diferentes do mesmo aviso
private val draining = Any()

// salvar a configuração não espera a fila inteira, só o envio em andamento
@Volatile
private var interrupted = false

/**
 * Sem servidor configurado nada entra na fila: o envio é opcional e vem desligado.
 * Roda dentro da transação da captura, para um aviso não ficar gravado e fora da fila.
 */
fun enqueue(context: Context, captureId: Long, notice: Notice) {
    if (endpoint(Settings(context).serverUrl) == null) return
    val event = read(notice) ?: return
    AppDatabase.get(context).dao().enqueue(captureId, UUID.randomUUID().toString(), System.currentTimeMillis()) { id ->
        eventJson(id, event)
    }
}

/** Fora da thread principal. Sem nada pendente não reagenda, para não zerar a espera entre tentativas. */
fun scheduleSend(context: Context) {
    if (endpoint(Settings(context).serverUrl) == null) return
    if (AppDatabase.get(context).dao().pendingCount() == 0) return
    val job = JobInfo.Builder(JOB_ID, ComponentName(context, SendService::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setBackoffCriteria(FIRST_RETRY_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
        .build()
    context.getSystemService(JobScheduler::class.java).schedule(job)
}

/** Fora da thread principal: espera o envio em andamento, para o token novo não ir ao servidor antigo. */
fun saveServer(context: Context, address: String, encrypt: Boolean, serverKey: String, keepPending: Boolean) {
    interrupted = true
    synchronized(draining) {
        interrupted = false
        val settings = Settings(context)
        val origin = serverOrigin(address)
        if (origin != null) {
            if (changesServer(settings.tokenOrigin, origin)) {
                settings.sealedToken = ""
                if (!keepPending) AppDatabase.get(context).dao().discardPending()
            }
            settings.tokenOrigin = origin
        }
        settings.serverUrl = address.trim()
        settings.encrypt = encrypt
        settings.serverKey = serverKey.trim()
        settings.lastSendError = ""
    }
    scheduleSend(context)
}

/** Para um token exposto: o atual deixa de ser usado e o celular precisa ser cadastrado de novo. */
fun renewToken(context: Context) {
    interrupted = true
    synchronized(draining) {
        interrupted = false
        Settings(context).sealedToken = ""
    }
}

class SendService : JobService() {
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        stopped = false
        executor.execute {
            val again = runCatching { synchronized(draining) { drain() } }
                .onFailure { Settings(this).lastSendError = it.javaClass.simpleName }
                .getOrDefault(true)
            jobFinished(params, again)
        }
        return true
    }

    // reenviar é inofensivo: o servidor reconhece o mesmo id
    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        return true
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    /** Devolve true quando sobrou algo para tentar depois. */
    private fun drain(): Boolean {
        val settings = Settings(this)
        val url = endpoint(settings.serverUrl) ?: return false
        val dao = AppDatabase.get(this).dao()
        for (queued in dao.pending()) {
            if (stopped || interrupted) return true
            // relê antes de cada envio: o aviso pode ter mudado ou sido apagado
            val item = dao.stillPending(queued.eventId) ?: continue
            val (status, response) = post(url, item.body, settings)
            val result = outcome(status, response)
            settings.lastSendError = if (result == Outcome.SENT) "" else "HTTP $status"
            when (result) {
                Outcome.SENT -> dao.mark(item.eventId, item.body, SendStatus.SENT)
                Outcome.REJECTED -> dao.mark(item.eventId, item.body, SendStatus.REJECTED)
                Outcome.RETRY -> return true
            }
        }
        return dao.pendingCount() > 0
    }

    private fun post(url: URL, event: String, settings: Settings): Pair<Int, String> {
        // cifra pedida e sem chave válida falha aqui: nunca cai para o envio aberto
        val secret = settings.encrypt
        val body = if (secret) encrypt(event, settings.serverKey) else event
        val encryption = if (secret) ENCRYPTION else ""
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
            connection.setRequestProperty("User-Agent", "gander")
            connection.setRequestProperty("X-Gander-Timestamp", timestamp.toString())
            val message = signingMessage(url, timestamp, encryption, body)
            connection.setRequestProperty("X-Gander-Signature", DeviceKeys.sign(message))
            if (encryption.isNotEmpty()) connection.setRequestProperty("X-Gander-Encryption", encryption)
            connection.outputStream.use { it.write(body.toByteArray()) }
            val status = connection.responseCode
            val response = if (status < 300) connection.inputStream.use { it.readStart() } else ""
            return status to response
        } finally {
            connection.disconnect()
        }
    }
}

// a resposta esperada tem poucos bytes; um endereço errado pode devolver uma página enorme
private fun java.io.InputStream.readStart(): String {
    val buffer = ByteArray(RESPONSE_LIMIT)
    var size = 0
    while (size < buffer.size) {
        val read = read(buffer, size, buffer.size - size)
        if (read < 0) break
        size += read
    }
    return String(buffer, 0, size)
}
