package io.github.richizo.gander.data

import android.content.Context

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
}
