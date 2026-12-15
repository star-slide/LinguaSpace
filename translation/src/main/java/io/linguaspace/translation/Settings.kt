package io.linguaspace.translation

import android.content.Context


class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val defaults = Endpoint()
    @Volatile var key: String = ""
        private set
    @Volatile var endpoint = Endpoint(
        prefs.getString("base", null) ?: defaults.base,
        prefs.getString("model", null) ?: defaults.model,
        prefs.getString("prompt", null) ?: defaults.prompt,
        prefs.getInt("timeout", 12), prefs.getInt("batch", 16), prefs.getInt("concurrency", 2)
    )
        private set
    @Synchronized fun keyFor(value: Endpoint) = if (value === endpoint) key else ""
    @Synchronized fun update(value: Endpoint, secret: String) {
        value.url()
        require(secret.all { it.code in 33..126 })
        key = ""
        if (endpoint.base != value.base) revokeOnline()
        endpoint = value
        key = secret
        prefs.edit().putString("base", value.base).putString("model", value.model)
            .putString("prompt", value.prompt).putInt("timeout", value.timeout)
            .putInt("batch", value.batch).putInt("concurrency", value.concurrency).apply()
    }
    fun revokeOnline() {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.endsWith(".online") }.forEach { editor.remove(it) }
        editor.apply()
    }
    fun get(app: String) = Profile(
        enabled = prefs.getBoolean("$app.enabled", true),
        online = prefs.getBoolean("$app.online", false),
        source = Source.entries.firstOrNull { it.name == prefs.getString("$app.source", "") } ?: Source.AUTO,
        safe = prefs.getBoolean("$app.safe", false)
    )
    fun set(app: String, value: Profile) {
        prefs.edit().putBoolean("$app.enabled", value.enabled).putBoolean("$app.online", value.online)
            .putString("$app.source", value.source.name).putBoolean("$app.safe", value.safe).apply()
    }
    fun favorite(app: String) = prefs.getBoolean("$app.favorite", false)
    fun star(app: String) = prefs.edit().putBoolean("$app.favorite", !favorite(app)).apply()
    fun remove(app: String) {
        val editor = prefs.edit()
        listOf("enabled","online","source","safe","favorite","failures").forEach { editor.remove("$app.$it") }
        editor.apply()
    }
    fun launched(app: String) {
        val count = prefs.getInt("$app.failures", 0)
        if (count >= 2) set(app, get(app).copy(safe = true))
        prefs.edit().putInt("$app.failures", count + 1).apply()
    }
    fun resumed(app: String) = prefs.edit().remove("$app.failures").apply()
    var cacheMb: Int
        get() = prefs.getInt("cache", 100)
        set(value) = prefs.edit().putInt("cache", value.coerceIn(4, 256)).apply()
}

