package com.itsazni.notificationforwarder.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

enum class AuthMode { NONE, BEARER, CUSTOM }

data class AppSettings(
    val webhookUrl: String,
    val webhookMethod: String,
    val forwardingEnabled: Boolean,
    val blockRulesRaw: String,
    val authMode: AuthMode,
    val bearerToken: String,
    val customHeadersRaw: String,
    val queryParamsRaw: String,
    val payloadTemplateRaw: String,
    val maxRetries: Int,
    val batchSize: Int
)

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("notif_settings", Context.MODE_PRIVATE)

    var webhookUrl: String
        get() = prefs.getString(KEY_WEBHOOK_URL, "") ?: ""
        set(value) = prefs.edit { putString(KEY_WEBHOOK_URL, value.trim()) }

    var forwardingEnabled: Boolean
        get() = prefs.getBoolean(KEY_FORWARDING_ENABLED, true)
        set(value) = prefs.edit { putBoolean(KEY_FORWARDING_ENABLED, value) }

    var blockRulesRaw: String
        get() = prefs.getString(KEY_BLOCK_RULES_RAW, "") ?: ""
        set(value) = prefs.edit { putString(KEY_BLOCK_RULES_RAW, value) }

    var authMode: AuthMode
        get() = AuthMode.valueOf(prefs.getString(KEY_AUTH_MODE, AuthMode.NONE.name)!!)
        set(value) = prefs.edit { putString(KEY_AUTH_MODE, value.name) }

    var bearerToken: String
        get() = prefs.getString(KEY_BEARER_TOKEN, "") ?: ""
        set(value) = prefs.edit { putString(KEY_BEARER_TOKEN, value.trim()) }

    var customHeadersRaw: String
        get() = prefs.getString(KEY_CUSTOM_HEADERS_RAW, "") ?: ""
        set(value) = prefs.edit { putString(KEY_CUSTOM_HEADERS_RAW, value) }

    var webhookMethod: String
        get() = prefs.getString(KEY_WEBHOOK_METHOD, "POST") ?: "POST"
        set(value) = prefs.edit { putString(KEY_WEBHOOK_METHOD, value.uppercase()) }

    var queryParamsRaw: String
        get() = prefs.getString(KEY_QUERY_PARAMS_RAW, "") ?: ""
        set(value) = prefs.edit { putString(KEY_QUERY_PARAMS_RAW, value) }

    var payloadTemplateRaw: String
        get() = prefs.getString(KEY_PAYLOAD_TEMPLATE_RAW, "") ?: ""
        set(value) = prefs.edit { putString(KEY_PAYLOAD_TEMPLATE_RAW, value) }

    var maxRetries: Int
        get() = prefs.getInt(KEY_MAX_RETRY, 10)
        set(value) = prefs.edit { putInt(KEY_MAX_RETRY, value.coerceIn(1, 20)) }

    var batchSize: Int
        get() = prefs.getInt(KEY_BATCH_SIZE, 20)
        set(value) = prefs.edit { putInt(KEY_BATCH_SIZE, value.coerceIn(1, 100)) }

    /** Post time of the newest notification handled, so a reconnect can pick up missed ones. */
    var lastPostTime: Long
        get() = prefs.getLong(KEY_LAST_POST_TIME, 0L)
        set(value) = prefs.edit { putLong(KEY_LAST_POST_TIME, value) }

    var lastRebindAt: Long
        get() = prefs.getLong(KEY_LAST_REBIND_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_LAST_REBIND_AT, value) }

    fun migratePackageFilter() {
        val mode = prefs.getString(KEY_FILTER_MODE, null) ?: return
        val packages = prefs.getString(KEY_FILTER_PACKAGES, "").orEmpty()
            .split(',', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() && '*' !in it }
            .distinct()
        val rules = when (mode) {
            "BLACKLIST" -> packages.map { "package=$it" }
            // One rule: block only if the package differs from every allowed package.
            "WHITELIST" -> listOf(packages.joinToString("; ") { "package!=$it" }.ifEmpty { "package=*" })
            else -> emptyList()
        }
        prefs.edit {
            if (rules.isNotEmpty()) {
                val existing = blockRulesRaw.lines()
                val added = rules - existing.map { it.trim() }.toSet()
                putString(KEY_BLOCK_RULES_RAW, (existing + added).joinToString("\n").trim())
            }
            remove(KEY_FILTER_MODE)
            remove(KEY_FILTER_PACKAGES)
        }
    }

    fun readAll(): AppSettings {
        return AppSettings(
            webhookUrl = webhookUrl,
            webhookMethod = webhookMethod,
            forwardingEnabled = forwardingEnabled,
            blockRulesRaw = blockRulesRaw,
            authMode = authMode,
            bearerToken = bearerToken,
            customHeadersRaw = customHeadersRaw,
            queryParamsRaw = queryParamsRaw,
            payloadTemplateRaw = payloadTemplateRaw,
            maxRetries = maxRetries,
            batchSize = batchSize
        )
    }

    fun parseQueryParams(): Map<String, String> {
        val map = linkedMapOf<String, String>()
        queryParamsRaw.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            val idx = trimmed.indexOf('=')
            if (idx > 0) {
                val key = trimmed.substring(0, idx).trim()
                val value = trimmed.substring(idx + 1).trim()
                if (key.isNotEmpty()) map[key] = value
            }
        }
        return map
    }

    fun parseHeaders(): Map<String, String> {
        val map = linkedMapOf<String, String>()
        customHeadersRaw.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || !trimmed.contains(':')) {
                return@forEach
            }
            val idx = trimmed.indexOf(':')
            val key = trimmed.substring(0, idx).trim()
            val value = trimmed.substring(idx + 1).trim()
            if (key.isNotEmpty()) {
                map[key] = value
            }
        }
        return map
    }

    companion object {
        private const val KEY_WEBHOOK_URL = "webhook_url"
        private const val KEY_FORWARDING_ENABLED = "forwarding_enabled"
        private const val KEY_FILTER_MODE = "filter_mode"
        private const val KEY_FILTER_PACKAGES = "filter_packages"
        private const val KEY_BLOCK_RULES_RAW = "block_rules_raw"
        private const val KEY_AUTH_MODE = "auth_mode"
        private const val KEY_BEARER_TOKEN = "bearer_token"
        private const val KEY_CUSTOM_HEADERS_RAW = "custom_headers_raw"
        private const val KEY_WEBHOOK_METHOD = "webhook_method"
        private const val KEY_QUERY_PARAMS_RAW = "query_params_raw"
        private const val KEY_PAYLOAD_TEMPLATE_RAW = "payload_template_raw"
        private const val KEY_MAX_RETRY = "max_retry"
        private const val KEY_BATCH_SIZE = "batch_size"
        private const val KEY_LAST_POST_TIME = "last_post_time"
        private const val KEY_LAST_REBIND_AT = "last_rebind_at"
    }
}
