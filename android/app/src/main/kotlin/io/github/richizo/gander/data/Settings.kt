package io.github.richizo.gander.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

class Settings(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var allowedApps: Set<String>
        get() = preferences.getStringSet("allowedApps", null).orEmpty().toSet()
        set(value) = preferences.edit().putStringSet("allowedApps", value).apply()

    var lastConnected: Long
        get() = preferences.getLong("lastConnected", 0)
        set(value) = preferences.edit().putLong("lastConnected", value).apply()

    var backgroundConfirmed: Boolean
        get() = preferences.getBoolean("backgroundConfirmed", false)
        set(value) = preferences.edit().putBoolean("backgroundConfirmed", value).apply()

    var autoUpdate: Boolean
        get() = preferences.getBoolean("autoUpdate", false)
        set(value) = preferences.edit().putBoolean("autoUpdate", value).apply()

    var lastUpdateCheck: Long
        get() = preferences.getLong("lastUpdateCheck", 0)
        set(value) = preferences.edit().putLong("lastUpdateCheck", value).apply()

    var foundVersion: String
        get() = preferences.getString("foundVersion", null).orEmpty()
        set(value) = preferences.edit().putString("foundVersion", value).apply()

    var deletedAt: Long
        get() = preferences.getLong("deletedAt", 0)
        set(value) = preferences.edit().putLong("deletedAt", value).apply()

    var serverUrl: String
        get() = preferences.getString("serverUrl", null).orEmpty()
        set(value) = preferences.edit().putString("serverUrl", value).apply()

    var serverKey: String
        get() = preferences.getString("serverKey", null).orEmpty()
        set(value) = preferences.edit().putString("serverKey", value).apply()

    var deviceId: String
        get() = preferences.getString("deviceId", null).orEmpty()
        set(value) = preferences.edit().putString("deviceId", value).apply()

    var sealedToken: String
        get() = preferences.getString("sealedToken", null).orEmpty()
        set(value) = preferences.edit().putString("sealedToken", value).apply()

    var encrypt: Boolean
        get() = preferences.getBoolean("encrypt", false)
        set(value) = preferences.edit().putBoolean("encrypt", value).apply()

    /** O envio roda em segundo plano: a tela precisa saber quando o erro muda. */
    fun sendErrors(): Flow<String> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "lastSendError") trySend(lastSendError)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(lastSendError)
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Por que o último envio não saiu, sem conteúdo: "HTTP 404" ou o tipo do erro. Vazio se saiu. */
    var lastSendError: String
        get() = preferences.getString("lastSendError", null).orEmpty()
        set(value) = preferences.edit().putString("lastSendError", value).apply()

    /** Servidor para o qual o token atual foi gerado. */
    var tokenOrigin: String
        get() = preferences.getString("tokenOrigin", null).orEmpty()
        set(value) = preferences.edit().putString("tokenOrigin", value).apply()
}
