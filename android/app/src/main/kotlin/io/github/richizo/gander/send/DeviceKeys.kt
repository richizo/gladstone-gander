package io.github.richizo.gander.send

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.richizo.gander.data.Settings
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Identidade do aparelho. As chaves nascem no Android Keystore e não saem dele. */
object DeviceKeys {
    private const val STORE = "AndroidKeyStore"
    private const val SIGNING = "gander-signing"
    private const val SEALING = "gander-sealing"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private val random = SecureRandom()

    private fun store() = KeyStore.getInstance(STORE).apply { load(null) }

    @Synchronized
    fun publicKey(): String {
        if (!store().containsAlias(SIGNING)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).apply {
                initialize(
                    KeyGenParameterSpec.Builder(SIGNING, KeyProperties.PURPOSE_SIGN)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build(),
                )
            }.generateKeyPair()
        }
        return Base64.getEncoder().encodeToString(store().getCertificate(SIGNING).publicKey.encoded)
    }

    fun sign(message: String): String {
        publicKey()
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(store().getKey(SIGNING, null) as java.security.PrivateKey)
        signature.update(message.toByteArray())
        return Base64.getEncoder().encodeToString(signature.sign())
    }

    private fun sealingKey(): SecretKey = store().getKey(SEALING, null) as SecretKey? ?: KeyGenerator
        .getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        .apply {
            init(
                KeyGenParameterSpec.Builder(SEALING, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }
        .generateKey()

    private fun seal(text: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, sealingKey()) }
        val encoder = Base64.getEncoder()
        return "${encoder.encodeToString(cipher.iv)}:${encoder.encodeToString(cipher.doFinal(text.toByteArray()))}"
    }

    private fun open(sealed: String): String {
        val (iv, data) = sealed.split(':').map { Base64.getDecoder().decode(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, sealingKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data))
    }

    /**
     * 256 bits: o código de cadastro leva o resumo, que só é seguro com um token assim.
     * Se não abrir, falha em vez de trocar: um token novo exige cadastrar o aparelho de novo.
     */
    @Synchronized
    fun token(settings: Settings): String = settings.sealedToken.takeIf { it.isNotEmpty() }?.let(::open) ?: run {
        val bytes = ByteArray(32).also(random::nextBytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        settings.sealedToken = seal(token)
        token
    }

    @Synchronized
    fun deviceId(settings: Settings): String = settings.deviceId.ifEmpty {
        val suffix = ByteArray(4).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        "android-$suffix".also { settings.deviceId = it }
    }

    /** O que a tela mostra para cadastrar: o código e a conferência. */
    fun registration(settings: Settings): Pair<String, String> {
        val id = deviceId(settings)
        val publicKey = publicKey()
        val hash = sha256Hex(token(settings))
        return registrationCode(id, publicKey, hash) to fingerprint(id, publicKey, hash)
    }
}
