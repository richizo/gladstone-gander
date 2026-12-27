package io.github.richizo.gander.send

import io.github.richizo.gander.bank.BankEvent
import io.github.richizo.gander.bank.Kind
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.net.URL
import java.security.KeyFactory
import java.security.KeyPair
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.time.LocalDateTime
import java.util.Base64

class ProtocolTest {
    // o mesmo arquivo que os testes do servidor leem
    private val vectors = JSONObject(File("../../server/test/vectors.json").readText())

    @Test
    fun eventHasOnlyTheFieldsTheServerAccepts() {
        val event = BankEvent(Kind.CARD_PURCHASE, "Itaú", 1234, "X".repeat(90), 3, LocalDateTime.of(2027, 3, 5, 9, 7, 30))
        val json = JSONObject(eventJson("id-1", event))
        assertEquals(setOf("id", "kind", "bank", "amountCents", "counterparty", "installments", "at"), json.keys().asSequence().toSet())
        assertEquals("card_purchase", json.getString("kind"))
        assertEquals("2027-03-05T09:07", json.getString("at"))
        assertEquals(80, json.getString("counterparty").length)
    }

    @Test
    fun registrationMatchesTheServer() {
        val device = vectors.getJSONObject("device")
        val id = device.getString("id")
        val publicKey = device.getString("publicKey")
        val hash = device.getString("tokenHash")

        assertEquals(hash, sha256Hex(device.getString("token")))
        assertEquals(device.getString("fingerprint"), fingerprint(id, publicKey, hash))
        val code = JSONObject(String(Base64.getUrlDecoder().decode(registrationCode(id, publicKey, hash))))
        assertEquals(setOf("v", "id", "publicKey", "tokenHash"), code.keys().asSequence().toSet())
        assertEquals(publicKey, code.getString("publicKey"))
    }

    @Test
    fun signsWhatTheServerChecks() {
        val signing = vectors.getJSONObject("signing")
        val message = signingMessage(
            URL(signing.getString("url")),
            signing.getLong("timestamp"),
            signing.getString("encryption"),
            signing.getString("body"),
        )
        assertEquals(signing.getString("message"), message)
    }

    @Test
    fun portOnlyWhenItIsNotTheDefault() {
        val host = { address: String -> signingMessage(URL(address), 1, "", "").split("\n")[2] }
        assertEquals("192.168.0.10:8080", host("http://192.168.0.10:8080/events"))
        assertEquals("gander.test", host("http://gander.test:80/events"))
    }

    @Test
    fun encryptsLikeTheServerExpects() {
        val vector = vectors.getJSONObject("encryption")
        fun bytes(name: String) = Base64.getDecoder().decode(vector.getString(name))
        val keys = KeyFactory.getInstance("EC")
        val ephemeral = KeyPair(
            keys.generatePublic(X509EncodedKeySpec(bytes("ephemeralPublicKey"))),
            keys.generatePrivate(PKCS8EncodedKeySpec(bytes("ephemeralPrivateKey"))),
        )
        val body = JSONObject(encrypt(vector.getString("plain"), vector.getString("serverPublicKey"), ephemeral, bytes("iv")))
        assertEquals(vector.getString("ephemeralPublicKey"), body.getString("epk"))
        assertEquals(vector.getString("iv"), body.getString("iv"))
        assertEquals(vector.getString("data"), body.getString("data"))
    }

    @Test
    fun acceptsHttpAndHttpsAddresses() {
        assertEquals("https://gander.test/events", endpoint(" https://gander.test/ ")?.toString())
        assertEquals("http://192.168.0.10:8080/api/events", endpoint("http://192.168.0.10:8080/api")?.toString())
        listOf("", "gander.test", "ftp://gander.test", "https://user:x@gander.test", "https://gander.test?a=1", "https://").forEach {
            assertNull(it, endpoint(it))
        }
    }

    @Test
    fun onlyAClearRefusalDropsAnEvent() {
        assertEquals(Outcome.SENT, outcome(201, """{"result":"inserted"}"""))
        assertEquals(Outcome.SENT, outcome(200, """{"result":"same"}"""))
        listOf("", "<html>ok</html>", """{"result":"conflict"}""").forEach { assertEquals(Outcome.RETRY, outcome(200, it)) }
        listOf(409, 413, 422).forEach { assertEquals(Outcome.REJECTED, outcome(it, "")) }
        // endereço ou cifra errados, cadastro pendente ou servidor fora
        listOf(301, 400, 401, 404, 429, 500, 503).forEach { assertEquals(Outcome.RETRY, outcome(it, "")) }
    }

    @Test
    fun aDifferentOriginIsAnotherServer() {
        assertEquals("https://gander.test", serverOrigin("https://Gander.Test:443/api/"))
        assertEquals("http://gander.test:8080", serverOrigin("http://gander.test:8080"))
        assertFalse(changesServer("", "https://a.test"))
        assertFalse(changesServer("https://a.test", serverOrigin("https://a.test/outro")))
        assertFalse(changesServer("https://a.test", null))
        assertTrue(changesServer("http://a.test", serverOrigin("https://a.test")))
        assertTrue(changesServer("https://a.test", "https://b.test"))
    }

    @Test
    fun warnsOnlyForPlainHttp() {
        assertTrue(usesPlainHttp("http://192.168.0.10"))
        assertFalse(usesPlainHttp("https://gander.test"))
        assertFalse(usesPlainHttp("lixo"))
    }

    @Test
    fun savesOnlyWhatCanSend() {
        val key = vectors.getJSONObject("encryption").getString("serverPublicKey")
        assertNull(formError("", true, ""))
        assertNull(formError("https://gander.test", false, ""))
        assertNull(formError("https://gander.test", true, " $key\n"))
        assertNotNull(formError("gander.test", false, ""))
        assertNotNull(formError("https://gander.test", true, ""))
        assertNotNull(formError("https://gander.test", true, "AAAA"))
    }

    @Test
    fun explainsWhetherItWillBeSentAgain() {
        assertEquals("", explainSendError(""))
        listOf(409, 413, 422).forEach { assertTrue(explainSendError("HTTP $it").contains("não será reenviado")) }
        listOf("HTTP 200", "HTTP 301", "HTTP 404").forEach { assertTrue(explainSendError(it).contains("endereço")) }
        assertTrue(explainSendError("IOException").contains("Nova tentativa"))
    }
}
