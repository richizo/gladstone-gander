package io.github.richizo.gander.send

import io.github.richizo.gander.bank.BankEvent
import org.json.JSONObject
import java.net.URI
import java.net.URL
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// o formato está em server/src; os vetores de server/test/vectors.json travam os dois lados

const val ENCRYPTION = "v1"

private const val PROTOCOL = "gander-v1"
private val minute = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

fun eventJson(id: String, event: BankEvent): String = JSONObject()
    .put("id", id)
    .put("kind", event.kind.name.lowercase(Locale.ROOT))
    .put("bank", event.bank)
    .put("amountCents", event.amountCents)
    .put("counterparty", event.counterparty.take(80))
    .put("installments", event.installments)
    .put("at", event.at.format(minute))
    .toString()

private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())

private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

fun sha256Hex(text: String) = hex(sha256(text))

fun registrationCode(id: String, publicKey: String, tokenHash: String): String {
    val json = JSONObject().put("v", 1).put("id", id).put("publicKey", publicKey).put("tokenHash", tokenHash)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(json.toString().toByteArray())
}

fun fingerprint(id: String, publicKey: String, tokenHash: String) =
    hex(sha256("$id|$publicKey|$tokenHash").copyOf(8)).chunked(4).joinToString(" ")

/** Endereço de envio a partir do que a pessoa digitou, ou null se não servir. */
fun endpoint(address: String): URL? {
    val uri = runCatching { URI(address.trim().trimEnd('/')) }.getOrNull() ?: return null
    val web = uri.scheme?.lowercase(Locale.ROOT) in setOf("http", "https")
    if (!web || uri.host == null || uri.userInfo != null || uri.query != null || uri.fragment != null) return null
    return URL("$uri/events")
}

fun signingMessage(url: URL, timestamp: Long, encryption: String, body: String): String {
    // o servidor compara com o host normalizado: minúsculo e sem a porta padrão
    val port = url.port.takeIf { it != -1 && it != url.defaultPort }
    val host = url.host.lowercase(Locale.ROOT) + port?.let { ":$it" }.orEmpty()
    return listOf(PROTOCOL, "POST", host, url.path, timestamp, encryption, sha256Hex(body)).joinToString("\n")
}

private fun hmac(key: ByteArray, data: ByteArray) =
    Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

private fun ephemeralKeys() =
    KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

/** ECDH com chave descartável, HKDF-SHA256 e AES-GCM, como o servidor abre. */
// chave e vetor só vêm de fora nos testes: repetidos, quebrariam o AES-GCM
internal fun encrypt(
    plain: String,
    serverPublicKey: String,
    ephemeral: KeyPair = ephemeralKeys(),
    iv: ByteArray = ByteArray(12).also { SecureRandom().nextBytes(it) },
): String {
    val base64 = Base64.getEncoder()
    val server = KeyFactory.getInstance("EC")
        .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(serverPublicKey.trim())))
    val shared = KeyAgreement.getInstance("ECDH").run {
        init(ephemeral.private)
        doPhase(server, true)
        generateSecret()
    }
    val salt = ephemeral.public.encoded
    // um bloco de HKDF já dá os 32 bytes da chave
    val key = hmac(hmac(salt, shared), PROTOCOL.toByteArray() + 1.toByte())
    val data = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        doFinal(plain.toByteArray())
    }
    return JSONObject()
        .put("epk", base64.encodeToString(salt))
        .put("iv", base64.encodeToString(iv))
        .put("data", base64.encodeToString(data))
        .toString()
}

enum class Outcome { SENT, REJECTED, RETRY }

fun outcome(status: Int, response: String) = when (status) {
    // uma página qualquer respondendo 200 não pode dar o aviso por enviado
    200, 201 -> if (acknowledged(response)) Outcome.SENT else Outcome.RETRY
    // o servidor entendeu e recusou este evento: repetir não muda a resposta
    409, 413, 422 -> Outcome.REJECTED
    // 400, 401, 404 e o resto são configuração ou servidor fora: o aviso continua na fila
    else -> Outcome.RETRY
}

private fun acknowledged(response: String) =
    runCatching { JSONObject(response).getString("result") }.getOrNull() in setOf("inserted", "same")

/** Protocolo, host e porta: mudou isso, é outro servidor. */
fun serverOrigin(address: String): String? = endpoint(address)?.let { url ->
    val port = url.port.takeIf { it != -1 && it != url.defaultPort }
    "${url.protocol.lowercase(Locale.ROOT)}://${url.host.lowercase(Locale.ROOT)}" + port?.let { ":$it" }.orEmpty()
}

/** O token de um servidor não vale para outro: quem o recebeu poderia reusá-lo. */
fun changesServer(tokenOrigin: String, origin: String?) =
    tokenOrigin.isNotEmpty() && origin != null && origin != tokenOrigin

fun usesPlainHttp(address: String) = serverOrigin(address)?.startsWith("http://") == true

private fun isServerKey(key: String) = runCatching {
    val bytes = Base64.getDecoder().decode(key.trim())
    val public = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes)) as ECPublicKey
    public.params.curve.field.fieldSize == 256
}.getOrDefault(false)

/** O que impede salvar, ou null. Endereço vazio desliga o envio. */
fun formError(address: String, encrypt: Boolean, serverKey: String): String? = when {
    address.isBlank() -> null
    endpoint(address) == null -> "Endereço inválido. Exemplo: https://meu-servidor.exemplo"
    encrypt && !isServerKey(serverKey) -> "Cole a chave pública do servidor, ou desligue a cifra extra"
    else -> null
}

fun explainSendError(error: String): String = when (error) {
    "" -> ""
    "HTTP 401" -> "O servidor não reconheceu o celular: cadastre o código, confira o relógio e toque em Tentar agora."
    "HTTP 400" -> "O servidor recusou o formato: confira se o endereço usa https e a chave da cifra."
    "HTTP 409", "HTTP 413", "HTTP 422" -> "O servidor recusou um aviso ($error). Ele não será reenviado."
    "HTTP 200", "HTTP 201", "HTTP 301", "HTTP 302", "HTTP 307", "HTTP 308", "HTTP 404" ->
        "O endereço não parece ser o do servidor ($error): confira."
    else -> "Não saiu ($error). Nova tentativa mais tarde."
}
