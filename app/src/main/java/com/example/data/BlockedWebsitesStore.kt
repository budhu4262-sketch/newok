package com.example.data

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class BlockedWebsitesStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()
    private val _rules = MutableStateFlow(loadRules())
    val rules: StateFlow<List<BlockedWebsiteRule>> = _rules.asStateFlow()

    private fun loadRules(): List<BlockedWebsiteRule> {
        val raw = prefs.getString(KEY_RULES_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<BlockedWebsiteRule>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val domain = normalizeDomain(o.optString("domain", ""))
                if (domain.isNotBlank()) {
                    list.add(
                        BlockedWebsiteRule(
                            domain = domain,
                            tempUnlockUntilMillis = o.optLong("tempUnlockUntilMillis", 0L),
                            addedAtMs = o.optLong("addedAtMs", System.currentTimeMillis())
                        )
                    )
                }
            }
            list.distinctBy { it.domain }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveRules(list: List<BlockedWebsiteRule>) {
        val arr = JSONArray().apply {
            list.forEach { rule ->
                put(JSONObject().apply {
                    put("domain", rule.domain)
                    put("tempUnlockUntilMillis", rule.tempUnlockUntilMillis)
                    put("addedAtMs", rule.addedAtMs)
                })
            }
        }
        prefs.edit().putString(KEY_RULES_JSON, arr.toString()).commit()
    }

    fun addBlockedWebsite(rawDomain: String): BlockedWebsiteRule? {
        val normalized = normalizeDomain(rawDomain)
        if (normalized.isBlank()) return null
        synchronized(lock) {
            val current = _rules.value.toMutableList()
            val idx = current.indexOfFirst { it.domain == normalized }
            val rule = if (idx >= 0) {
                current[idx].copy(tempUnlockUntilMillis = 0L)
            } else {
                BlockedWebsiteRule(domain = normalized, tempUnlockUntilMillis = 0L)
            }
            if (idx >= 0) {
                current[idx] = rule
            } else {
                current.add(0, rule)
            }
            saveRules(current)
            _rules.value = current
            return rule
        }
    }

    fun removeBlockedWebsite(rawDomain: String): Boolean {
        val normalized = normalizeDomain(rawDomain)
        if (normalized.isBlank()) return false
        synchronized(lock) {
            val current = _rules.value
            val filtered = current.filterNot {
                it.domain == normalized ||
                    it.domain.removeSuffix(".com").equals(normalized.removeSuffix(".com"), ignoreCase = true)
            }
            if (filtered.size == current.size) return false
            saveRules(filtered)
            _rules.value = filtered
            return true
        }
    }

    fun grantTempPass(rawDomain: String, durationMinutes: Int): BlockedWebsiteRule? {
        val normalized = normalizeDomain(rawDomain)
        if (normalized.isBlank()) return null
        val unlockUntil = System.currentTimeMillis() + durationMinutes.coerceAtLeast(1) * 60_000L
        synchronized(lock) {
            val current = _rules.value.toMutableList()
            val idx = current.indexOfFirst {
                it.domain == normalized ||
                    it.domain.removeSuffix(".com").equals(normalized.removeSuffix(".com"), ignoreCase = true)
            }
            if (idx < 0) return null
            val updated = current[idx].copy(tempUnlockUntilMillis = unlockUntil)
            current[idx] = updated
            saveRules(current)
            _rules.value = current
            return updated
        }
    }

    fun findBlockedMatch(rawUrlOrBarText: String, nowMs: Long = System.currentTimeMillis()): BlockedWebsiteRule? {
        return matchBlockedUrl(rawUrlOrBarText, _rules.value, nowMs)
    }

    fun activeBlockedDomains(nowMs: Long = System.currentTimeMillis()): List<String> {
        return _rules.value
            .filter { nowMs > it.tempUnlockUntilMillis }
            .map { it.domain }
    }

    companion object {
        private const val PREFS_NAME = "bm_web_guard_prefs"
        private const val KEY_RULES_JSON = "blocked_websites_v1"

        @Volatile
        private var instance: BlockedWebsitesStore? = null

        fun getInstance(context: Context): BlockedWebsitesStore {
            return instance ?: synchronized(this) {
                instance ?: BlockedWebsitesStore(context.applicationContext).also { instance = it }
            }
        }

        /**
         * Normalizes user-entered site or URL into a clean lowercase domain/keyword.
         * Example: "https://www.Instagram.com/reels" -> "instagram.com"
         */
        fun normalizeDomain(raw: String): String {
            var s = raw.trim().lowercase(Locale.US)
            if (s.isBlank()) return ""
            s = s.substringAfter("://", s)
            s = s.substringBefore('/')
            s = s.substringBefore('?')
            s = s.substringBefore('#')
            s = s.substringBefore(':')
            if (s.startsWith("www.")) {
                s = s.removePrefix("www.")
            }
            s = s.trim('.')
            // Ignore search queries with spaces or invalid characters
            if (s.contains(' ') || s.length < 2) return ""
            return s
        }

        /**
         * Extracts the host portion of Chrome's url_bar text (which often omits https://).
         */
        fun extractHost(rawUrlText: String): String {
            val trimmed = rawUrlText.trim().lowercase(Locale.US)
            if (trimmed.isBlank() || trimmed.contains(' ')) return ""
            val withoutScheme = trimmed.substringAfter("://", trimmed)
            val hostPort = withoutScheme
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
            val host = hostPort.substringBefore(':').trim('.')
            return if (host.contains('.')) host else ""
        }

        /**
         * Matches both root domains (e.g., instagram.com) and subdomains (e.g., m.instagram.com,
         * www.instagram.com) against active rules whose temporary unlock pass has expired.
         */
        fun matchBlockedUrl(
            rawUrlText: String,
            rules: List<BlockedWebsiteRule>,
            nowMs: Long = System.currentTimeMillis()
        ): BlockedWebsiteRule? {
            if (rules.isEmpty()) return null
            val host = extractHost(rawUrlText)
            if (host.isBlank()) return null

            for (rule in rules) {
                if (nowMs <= rule.tempUnlockUntilMillis) continue
                val domain = normalizeDomain(rule.domain)
                if (domain.isBlank()) continue

                if (domain.contains('.')) {
                    if (host == domain || host.endsWith(".$domain")) {
                        return rule
                    }
                } else {
                    // Single keyword rule (e.g. "instagram") matches domain labels
                    val labels = host.split('.')
                    if (labels.any { it == domain }) {
                        return rule
                    }
                }
            }
            return null
        }
    }
}
