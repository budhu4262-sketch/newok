package com.example.ai

import com.example.data.BlockedWebsitesStore
import com.example.data.BmActionParams
import com.example.data.BmActionType
import com.example.data.BmParsedResponse
import java.util.Locale

sealed class OfflineRouteOutcome {
    data class ActionCommand(val parsed: BmParsedResponse) : OfflineRouteOutcome()
    data object WaterIncrement : OfflineRouteOutcome()
    data object DailySummary : OfflineRouteOutcome()
    data object NotMatched : OfflineRouteOutcome()
}

object OfflineCommandRouter {

    fun parse(rawInput: String): OfflineRouteOutcome {
        val clean = rawInput.trim()
        val lower = clean.lowercase(Locale.US)
        if (clean.isBlank()) return OfflineRouteOutcome.NotMatched

        // Daily plan / summary query
        if (lower.contains("aaj ka plan") ||
            lower.contains("daily summary") ||
            lower.contains("today plan") ||
            lower.contains("aaj ka schedule")
        ) {
            return OfflineRouteOutcome.DailySummary
        }

        // Water increment
        if (lower == "water +1" ||
            lower.contains("paani pi liya") ||
            lower.contains("pani pi liya") ||
            lower.contains("drank water") ||
            lower.contains("log water")
        ) {
            return OfflineRouteOutcome.WaterIncrement
        }

        // Chrome Web Guard: Unblock <site> (supports optional "10 min" temporary pass)
        if (lower.contains("unblock")) {
            val minsMatch = Regex("(\\d+)\\s*(m|min|minute|minutes)\\b").find(lower)
            val durationMin = minsMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 240) ?: 0
            val siteCandidate = extractSiteFromText(clean, isUnblock = true)
            if (siteCandidate.isNotBlank()) {
                val speakMsg = if (durationMin > 0) {
                    "$siteCandidate ko $durationMin minute ke liye unblock kar diya."
                } else {
                    "$siteCandidate ko Web Guard se hata diya."
                }
                return OfflineRouteOutcome.ActionCommand(
                    BmParsedResponse(
                        thought = "Offline Web Guard unblock matched for $siteCandidate",
                        speak = speakMsg,
                        action = BmActionType.UNBLOCK_WEBSITE,
                        params = BmActionParams(domain = siteCandidate, durationMinutes = durationMin)
                    )
                )
            }
        }

        // Chrome Web Guard: Block <site>
        if (lower.startsWith("block ") || lower.contains(" block kar") || lower.contains("website block")) {
            val siteCandidate = extractSiteFromText(clean, isUnblock = false)
            if (siteCandidate.isNotBlank()) {
                return OfflineRouteOutcome.ActionCommand(
                    BmParsedResponse(
                        thought = "Offline Web Guard block matched for $siteCandidate",
                        speak = "$siteCandidate block kar diya Chrome Web Guard mein.",
                        action = BmActionType.BLOCK_WEBSITE,
                        params = BmActionParams(domain = siteCandidate)
                    )
                )
            }
        }

        // WhatsApp Video / Voice Calls
        if (lower.contains("whatsapp") && (lower.contains("call") || lower.contains("lagao") || lower.contains("karo"))) {
            val isVideo = lower.contains("video")
            val callType = if (isVideo) "WHATSAPP_VIDEO" else "WHATSAPP_VOICE"
            val contact = extractWhatsAppCallContact(clean)
            if (contact.isNotBlank()) {
                val label = if (isVideo) "WhatsApp video" else "WhatsApp"
                return OfflineRouteOutcome.ActionCommand(
                    BmParsedResponse(
                        thought = "Offline WhatsApp call ($callType) matched for $contact",
                        speak = "$contact ko $label call laga rahi hoon.",
                        action = BmActionType.CALL_CONTACT,
                        params = BmActionParams(contactName = contact, callType = callType)
                    )
                )
            }
        }

        // Flashlight / Torch ON or OFF
        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("flash")) {
            val isOff = lower.contains("off") || lower.contains("band")
            return OfflineRouteOutcome.ActionCommand(
                BmParsedResponse(
                    thought = "Offline flashlight toggle matched",
                    speak = if (isOff) "Flashlight band kar diya." else "Flashlight on kar diya.",
                    action = BmActionType.TOGGLE_FLASHLIGHT,
                    params = BmActionParams(state = if (isOff) "OFF" else "ON")
                )
            )
        }

        // Timer <X> min
        val timerMatch = Regex("timer\\s+(\\d+)|(\\d+)\\s*(min|minute|minutes|m)\\b.*timer").find(lower)
        if (timerMatch != null) {
            val minsStr = timerMatch.groupValues.drop(1).firstOrNull { it.isNotBlank() && it.all(Char::isDigit) }
            val mins = minsStr?.toIntOrNull()?.coerceIn(1, 240)
            if (mins != null) {
                return OfflineRouteOutcome.ActionCommand(
                    BmParsedResponse(
                        thought = "Offline timer matched for $mins minutes",
                        speak = "$mins minute ka timer set kar diya.",
                        action = BmActionType.SET_TIMER,
                        params = BmActionParams(durationMinutes = mins, reminderTitle = "BM Timer")
                    )
                )
            }
        }

        // YouTube <query>
        if (lower.startsWith("youtube")) {
            val q = clean.substring(7)
                .trim()
                .replace(Regex("^(pe|par|on|search|kholo|open)\\s+", RegexOption.IGNORE_CASE), "")
                .trim()
            return OfflineRouteOutcome.ActionCommand(
                BmParsedResponse(
                    thought = "Offline YouTube launch matched",
                    speak = if (q.isBlank()) "YouTube khol rahi hoon." else "YouTube pe $q search kar rahi hoon.",
                    action = BmActionType.OPEN_YOUTUBE,
                    params = BmActionParams(query = q)
                )
            )
        }

        // Call <name>
        if (lower.startsWith("call ")) {
            val target = clean.substring(5).trim()
            if (target.isNotBlank()) {
                return OfflineRouteOutcome.ActionCommand(
                    BmParsedResponse(
                        thought = "Offline SIM call matched for $target",
                        speak = "$target ko call laga rahi hoon.",
                        action = BmActionType.CALL_CONTACT,
                        params = BmActionParams(contactName = target, callType = "SIM")
                    )
                )
            }
        }

        // Open <app>
        if (lower.startsWith("open ")) {
            val app = clean.substring(5).trim()
            if (app.isNotBlank()) {
                return if (app.equals("youtube", ignoreCase = true)) {
                    OfflineRouteOutcome.ActionCommand(
                        BmParsedResponse(
                            thought = "Offline YouTube launch matched",
                            speak = "YouTube khol rahi hoon.",
                            action = BmActionType.OPEN_YOUTUBE
                        )
                    )
                } else {
                    OfflineRouteOutcome.ActionCommand(
                        BmParsedResponse(
                            thought = "Offline app launch matched for $app",
                            speak = "$app khol rahi hoon.",
                            action = BmActionType.OPEN_APP,
                            params = BmActionParams(appName = app)
                        )
                    )
                }
            }
        }

        return OfflineRouteOutcome.NotMatched
    }

    private fun extractSiteFromText(raw: String, isUnblock: Boolean): String {
        val tokens = raw.split(Regex("\\s+"))
        // Prefer an explicit domain containing a dot (e.g. instagram.com, m.reddit.com)
        val dotToken = tokens.firstOrNull { t ->
            val norm = BlockedWebsitesStore.normalizeDomain(t)
            norm.contains('.') && norm.length >= 4
        }
        if (dotToken != null) {
            return BlockedWebsitesStore.normalizeDomain(dotToken)
        }
        // Fallback: grab known site keyword after block/unblock or before block/unblock
        val stopWords = setOf(
            "block", "unblock", "kar", "karo", "do", "karna", "website", "site",
            "chrome", "mein", "pe", "se", "ko", "for", "ke", "liye", "min", "minute", "minutes"
        )
        val candidate = tokens
            .map { it.trim(',', '.', ':', ';', '!', '?').lowercase(Locale.US) }
            .firstOrNull { tok ->
                tok.length >= 3 && tok !in stopWords && !tok.all(Char::isDigit)
            }.orEmpty()
        if (candidate.isBlank()) return ""
        return if (isUnblock) candidate else "$candidate.com"
    }

    private fun extractWhatsAppCallContact(raw: String): String {
        var cleaned = raw.trim()
        // Pattern 1: "whatsapp video call Papa" / "whatsapp call Rahul"
        val afterCall = Regex("whatsapp\\s+(?:video\\s+|voice\\s+)?call\\s+(.+)", RegexOption.IGNORE_CASE)
            .find(cleaned)?.groupValues?.getOrNull(1)
        if (!afterCall.isNullOrBlank()) {
            return afterCall.replace(Regex("\\b(kar|karo|lagao|laga)\\b", RegexOption.IGNORE_CASE), "").trim()
        }
        // Pattern 2: "Papa ko whatsapp video call lagao"
        val beforeKo = Regex("^(.+?)\\s+(?:ko|to)\\s+whatsapp", RegexOption.IGNORE_CASE)
            .find(cleaned)?.groupValues?.getOrNull(1)
        if (!beforeKo.isNullOrBlank()) {
            return beforeKo.trim()
        }
        cleaned = cleaned.replace(
            Regex("\\b(whatsapp|video|voice|call|karo|kar|lagao|laga|ko|on)\\b", RegexOption.IGNORE_CASE),
            " "
        )
        return cleaned.replace(Regex("\\s+"), " ").trim()
    }
}
