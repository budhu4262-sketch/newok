package com.example.ai

import com.example.data.BmActionParams
import com.example.data.BmActionStep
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

        // Flashlight / Torch ON or OFF
        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("flash")) {
            val isOff = lower.contains("off") || lower.contains("band")
            return OfflineRouteOutcome.ActionCommand(
                BmParsedResponse(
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
                        speak = "$target ko call laga rahi hoon.",
                        action = BmActionType.CALL_CONTACT,
                        params = BmActionParams(contactName = target)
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
                            speak = "YouTube khol rahi hoon.",
                            action = BmActionType.OPEN_YOUTUBE
                        )
                    )
                } else {
                    OfflineRouteOutcome.ActionCommand(
                        BmParsedResponse(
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
}
