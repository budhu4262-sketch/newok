package com.example.actions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.example.accessibility.BMAccessibilityService
import com.example.accessibility.WhatsAppAutomationState
import com.example.data.BlockedWebsitesStore
import com.example.data.BmActionParams
import com.example.data.BmActionType
import com.example.data.ContactCandidate
import com.example.data.MemoryFact
import com.example.data.ReminderCategory
import com.example.data.ReminderItem
import com.example.data.ReminderRecurrence
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

sealed class ActionExecutionOutcome {
    data class Executed(val badge: String, val detail: String) : ActionExecutionOutcome()
    data class NeedsDisambiguation(
        val candidates: List<ContactCandidate>,
        val actionType: BmActionType,
        val params: BmActionParams,
        val badge: String
    ) : ActionExecutionOutcome()
    data class InfoOnly(val badge: String = "") : ActionExecutionOutcome()
}

class ActionExecutor(private val context: Context) {

    private val blockedWebsitesStore = BlockedWebsitesStore.getInstance(context)

    fun execute(
        action: BmActionType,
        params: BmActionParams,
        memoryFacts: List<MemoryFact>,
        onSaveMemory: (String) -> Unit,
        onSaveReminder: (ReminderItem) -> Unit
    ): ActionExecutionOutcome {
        return when (action) {
            BmActionType.NONE -> ActionExecutionOutcome.InfoOnly()

            BmActionType.CALL_CONTACT -> handleCallContact(params, memoryFacts)

            BmActionType.SEND_WHATSAPP -> handleSendWhatsApp(params, memoryFacts)

            BmActionType.OPEN_YOUTUBE -> handleOpenYouTube(params.query)

            BmActionType.OPEN_APP -> handleOpenApp(params.appName)

            BmActionType.SET_REMINDER -> handleSetReminder(params, onSaveReminder)

            BmActionType.SAVE_MEMORY -> {
                val fact = params.memoryFact.ifBlank { params.message }.trim()
                if (fact.isNotBlank()) {
                    onSaveMemory(fact)
                    ActionExecutionOutcome.Executed(
                        badge = "✓ Saved to Memory",
                        detail = fact
                    )
                } else {
                    ActionExecutionOutcome.Executed("⚠ Nothing to save", "Empty memory fact")
                }
            }

            BmActionType.SET_ALARM -> handleSetAlarm(params)

            BmActionType.SET_TIMER -> handleSetTimer(params)

            BmActionType.TOGGLE_FLASHLIGHT -> handleToggleFlashlight(params.state)

            BmActionType.WEB_SEARCH -> handleWebSearch(params.query)

            BmActionType.MAPS_NAVIGATE -> handleMapsNavigate(params.query)

            BmActionType.BLOCK_WEBSITE -> handleBlockWebsite(params)

            BmActionType.UNBLOCK_WEBSITE -> handleUnblockWebsite(params)
        }
    }

    fun executeWithSelectedCandidate(
        action: BmActionType,
        params: BmActionParams,
        candidate: ContactCandidate
    ): ActionExecutionOutcome {
        return when (action) {
            BmActionType.CALL_CONTACT -> launchCallByType(
                displayName = candidate.name,
                phone = candidate.phoneNumber,
                callType = params.callType
            )
            BmActionType.SEND_WHATSAPP -> launchWhatsAppIntent(
                contactName = candidate.name,
                phoneRaw = candidate.phoneNumber,
                message = params.message
            )
            else -> ActionExecutionOutcome.InfoOnly()
        }
    }

    private fun handleBlockWebsite(params: BmActionParams): ActionExecutionOutcome {
        val rawSite = params.domain
            .ifBlank { params.query }
            .ifBlank { params.appName }
            .trim()
        val added = blockedWebsitesStore.addBlockedWebsite(rawSite)
        return if (added != null) {
            ActionExecutionOutcome.Executed(
                badge = "✓ Web Guard Blocked: ${added.domain}",
                detail = "Chrome stays open; ${added.domain} redirects to Google"
            )
        } else {
            ActionExecutionOutcome.Executed(
                badge = "⚠ Valid domain missing",
                detail = "Example: instagram.com"
            )
        }
    }

    private fun handleUnblockWebsite(params: BmActionParams): ActionExecutionOutcome {
        val rawSite = params.domain
            .ifBlank { params.query }
            .ifBlank { params.appName }
            .trim()
        val durationMin = params.durationMinutes
        if (rawSite.isBlank()) {
            return ActionExecutionOutcome.Executed("⚠ Site name missing", "")
        }
        return if (durationMin > 0) {
            val updated = blockedWebsitesStore.grantTempPass(rawSite, durationMin)
            if (updated != null) {
                ActionExecutionOutcome.Executed(
                    badge = "✓ ${updated.domain} unlocked for ${durationMin}m",
                    detail = "Temporary pass active"
                )
            } else {
                ActionExecutionOutcome.Executed(
                    badge = "⚠ Not in Web Guard: $rawSite",
                    detail = ""
                )
            }
        } else {
            val removed = blockedWebsitesStore.removeBlockedWebsite(rawSite)
            if (removed) {
                ActionExecutionOutcome.Executed(
                    badge = "✓ Web Guard Unblocked: $rawSite",
                    detail = "Removed permanently"
                )
            } else {
                ActionExecutionOutcome.Executed(
                    badge = "⚠ Not in Web Guard: $rawSite",
                    detail = ""
                )
            }
        }
    }

    private fun handleCallContact(
        params: BmActionParams,
        memoryFacts: List<MemoryFact>
    ): ActionExecutionOutcome {
        val target = params.contactName.trim()
        val callType = params.callType.trim().uppercase(Locale.US).ifBlank { "SIM" }
        if (target.isBlank()) {
            return ActionExecutionOutcome.Executed("⚠ Missing contact", "No contact specified")
        }

        // Direct phone number passed
        if (target.count { it.isDigit() } >= 7) {
            return launchCallByType(target, target, callType)
        }

        // Check memory nickname map first
        resolvePhoneFromMemory(target, memoryFacts)?.let { memPhone ->
            return launchCallByType(target, memPhone, callType)
        }

        if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
            return ActionExecutionOutcome.Executed(
                badge = "⚠ Contacts permission needed",
                detail = "Grant Contacts permission in Settings or save \"$target = +91...\" in Memory."
            )
        }

        val resolvedNameQuery = resolveAliasFromMemory(target, memoryFacts) ?: target
        val candidates = queryContacts(resolvedNameQuery)
        return when {
            candidates.isEmpty() -> ActionExecutionOutcome.Executed(
                badge = "⚠ Contact not found: $target",
                detail = "No matching contact found"
            )
            candidates.size == 1 -> launchCallByType(
                displayName = candidates.first().name,
                phone = candidates.first().phoneNumber,
                callType = callType
            )
            else -> ActionExecutionOutcome.NeedsDisambiguation(
                candidates = candidates.take(5),
                actionType = BmActionType.CALL_CONTACT,
                params = params,
                badge = "Pick contact to call"
            )
        }
    }

    private fun launchCallByType(
        displayName: String,
        phone: String,
        callType: String
    ): ActionExecutionOutcome {
        val normalizedType = callType.trim().uppercase(Locale.US)
        if (normalizedType == "WHATSAPP_VOICE" || normalizedType == "WHATSAPP_VIDEO") {
            val mimeType = if (normalizedType == "WHATSAPP_VIDEO") {
                MIME_WHATSAPP_VIDEO
            } else {
                MIME_WHATSAPP_VOICE
            }
            val dataId = findWhatsAppCallDataId(displayName, phone, mimeType)
            if (dataId != null && isPackageInstalled("com.whatsapp")) {
                val waIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse("content://com.android.contacts/data/$dataId"), mimeType)
                    setPackage("com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(waIntent)
                    val label = if (normalizedType == "WHATSAPP_VIDEO") {
                        "✓ WhatsApp Video calling $displayName..."
                    } else {
                        "✓ WhatsApp Voice calling $displayName..."
                    }
                    return ActionExecutionOutcome.Executed(badge = label, detail = phone)
                } catch (_: Exception) {
                    // Fall through to SIM call per user confirmation
                }
            }
            // Confirmed Decision 2: Fall back to regular SIM phone call when WhatsApp VoIP entry is absent
            val simOutcome = launchCallIntent(displayName, phone)
            return if (simOutcome is ActionExecutionOutcome.Executed && simOutcome.badge.startsWith("✓")) {
                simOutcome.copy(
                    badge = "${simOutcome.badge} (WhatsApp VoIP unavailable -> SIM)"
                )
            } else {
                simOutcome
            }
        }
        return launchCallIntent(displayName, phone)
    }

    private fun findWhatsAppCallDataId(
        displayName: String,
        phone: String,
        mimeType: String
    ): Long? {
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) return null
        val targetDigits = phone.filter { it.isDigit() }.takeLast(10)
        val cleanName = displayName.trim()

        val projection = arrayOf(
            ContactsContract.Data._ID,
            ContactsContract.Data.DISPLAY_NAME,
            ContactsContract.Data.DATA1,
            ContactsContract.Data.DATA3
        )
        val selection = "${ContactsContract.Data.MIMETYPE} = ?"
        val selectionArgs = arrayOf(mimeType)

        return try {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.Data._ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.Data.DISPLAY_NAME)
                val data1Idx = cursor.getColumnIndex(ContactsContract.Data.DATA1)
                var nameMatchId: Long? = null

                while (cursor.moveToNext()) {
                    if (idIdx < 0) continue
                    val id = cursor.getLong(idIdx)
                    val rowName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty().trim() else ""
                    val rowData1 = if (data1Idx >= 0) cursor.getString(data1Idx).orEmpty() else ""
                    val rowDigits = rowData1.filter { it.isDigit() }.takeLast(10)

                    if (targetDigits.length >= 7 && rowDigits == targetDigits) {
                        return@use id
                    }
                    if (nameMatchId == null && cleanName.isNotBlank() &&
                        rowName.equals(cleanName, ignoreCase = true)
                    ) {
                        nameMatchId = id
                    }
                }
                nameMatchId
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun launchCallIntent(displayName: String, phone: String): ActionExecutionOutcome {
        val cleanedPhone = phone.replace(Regex("[^0-9+]"), "")
        if (cleanedPhone.isBlank()) {
            return ActionExecutionOutcome.Executed("⚠ Invalid phone number", displayName)
        }
        val canDirectCall = hasPermission(Manifest.permission.CALL_PHONE)
        val intent = Intent(if (canDirectCall) Intent.ACTION_CALL else Intent.ACTION_DIAL).apply {
            data = Uri.parse("tel:$cleanedPhone")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ActionExecutionOutcome.Executed(
                badge = if (canDirectCall) "✓ Calling $displayName..." else "✓ Dialing $displayName...",
                detail = cleanedPhone
            )
        } catch (e: Exception) {
            ActionExecutionOutcome.Executed("⚠ Call failed", e.localizedMessage ?: "No dialer found")
        }
    }

    private fun handleSendWhatsApp(
        params: BmActionParams,
        memoryFacts: List<MemoryFact>
    ): ActionExecutionOutcome {
        val target = params.contactName.trim()
        val message = params.message.trim()
        if (target.isBlank()) {
            return ActionExecutionOutcome.Executed("⚠ Missing contact", "Specify who to message")
        }

        if (target.count { it.isDigit() } >= 10) {
            return launchWhatsAppIntent(target, target, message)
        }

        resolvePhoneFromMemory(target, memoryFacts)?.let { memPhone ->
            return launchWhatsAppIntent(target, memPhone, message)
        }

        if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
            return ActionExecutionOutcome.Executed(
                badge = "⚠ Contacts permission needed",
                detail = "Grant Contacts permission in Settings or save \"$target = +91...\" in Memory."
            )
        }

        val resolvedQuery = resolveAliasFromMemory(target, memoryFacts) ?: target
        val candidates = queryContacts(resolvedQuery)
        return when {
            candidates.isEmpty() -> ActionExecutionOutcome.Executed(
                badge = "⚠ Contact not found: $target",
                detail = "No matching contact found"
            )
            candidates.size == 1 -> launchWhatsAppIntent(
                contactName = candidates.first().name,
                phoneRaw = candidates.first().phoneNumber,
                message = message
            )
            else -> ActionExecutionOutcome.NeedsDisambiguation(
                candidates = candidates.take(5),
                actionType = BmActionType.SEND_WHATSAPP,
                params = params,
                badge = "Pick contact for WhatsApp"
            )
        }
    }

    private fun launchWhatsAppIntent(
        contactName: String,
        phoneRaw: String,
        message: String
    ): ActionExecutionOutcome {
        val formattedPlus91 = formatIndianWhatsAppNumber(phoneRaw)
        val waApiDigits = formattedPlus91.removePrefix("+")
        if (waApiDigits.length < 10) {
            return ActionExecutionOutcome.Executed("⚠ Invalid WhatsApp number", phoneRaw)
        }

        val accessibilityActive = BMAccessibilityService.isEnabled(context)
        if (accessibilityActive) {
            WhatsAppAutomationState.arm()
        }

        val url = "https://api.whatsapp.com/send?phone=$waApiDigits&text=${Uri.encode(message)}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            when {
                isPackageInstalled("com.whatsapp") -> setPackage("com.whatsapp")
                isPackageInstalled("com.whatsapp.w4b") -> setPackage("com.whatsapp.w4b")
            }
        }

        return try {
            context.startActivity(intent)
            val badge = if (accessibilityActive) {
                "✓ WhatsApp auto-sending to $contactName"
            } else {
                "✓ WhatsApp opened for $contactName (tap Send)"
            }
            ActionExecutionOutcome.Executed(badge = badge, detail = formattedPlus91)
        } catch (_: Exception) {
            WhatsAppAutomationState.disarm()
            ActionExecutionOutcome.Executed(
                badge = "⚠ WhatsApp not installed",
                detail = "Could not open WhatsApp for $contactName"
            )
        }
    }

    /**
     * Normalizes local 10-digit numbers to +91XXXXXXXXXX per user choice.
     */
    fun formatIndianWhatsAppNumber(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return when {
            raw.trim().startsWith("+") && digits.length >= 10 -> "+$digits"
            digits.length == 10 -> "+91$digits"
            digits.length == 11 && digits.startsWith("0") -> "+91${digits.drop(1)}"
            digits.length == 12 && digits.startsWith("91") -> "+$digits"
            else -> "+$digits"
        }
    }

    private fun handleOpenYouTube(query: String): ActionExecutionOutcome {
        val q = query.trim()
        return try {
            val intent = if (q.isBlank()) {
                context.packageManager.getLaunchIntentForPackage("com.google.android.youtube")
                    ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com"))
            } else {
                val url = "https://www.youtube.com/results?search_query=${Uri.encode(q)}"
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    if (isPackageInstalled("com.google.android.youtube")) {
                        setPackage("com.google.android.youtube")
                    }
                }
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            val badge = if (q.isBlank()) "✓ Opening YouTube" else "✓ YouTube: $q"
            ActionExecutionOutcome.Executed(badge, q)
        } catch (e: Exception) {
            ActionExecutionOutcome.Executed("⚠ YouTube unavailable", e.localizedMessage ?: "Failed")
        }
    }

    private fun handleOpenApp(appName: String): ActionExecutionOutcome {
        val target = appName.trim()
        if (target.isBlank()) {
            return ActionExecutionOutcome.Executed("⚠ App name missing", "")
        }
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = pm.queryIntentActivities(mainIntent, 0)
        val normalizedTarget = target.lowercase(Locale.US)

        val bestMatch = resolved.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().lowercase(Locale.US)
            label == normalizedTarget
        } ?: resolved.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().lowercase(Locale.US)
            label.contains(normalizedTarget) || normalizedTarget.contains(label)
        }

        if (bestMatch != null) {
            val pkg = bestMatch.activityInfo.packageName
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                val appLabel = bestMatch.loadLabel(pm).toString()
                return ActionExecutionOutcome.Executed("✓ Opening $appLabel", pkg)
            }
        }
        return ActionExecutionOutcome.Executed("⚠ App not found: $target", "Not installed")
    }

    private fun handleSetReminder(
        params: BmActionParams,
        onSaveReminder: (ReminderItem) -> Unit
    ): ActionExecutionOutcome {
        val title = params.reminderTitle.ifBlank { params.message }.ifBlank { "BM Reminder" }.trim()
        val category = ReminderCategory.fromRaw(params.reminderCategory)
        val now = System.currentTimeMillis()

        val item = if (params.delayMinutes > 0) {
            val triggerAt = now + params.delayMinutes * 60_000L
            val timeStr = SimpleDateFormat("HH:mm", Locale.US).format(Date(triggerAt))
            ReminderItem(
                id = UUID.randomUUID().toString(),
                title = title,
                category = category,
                recurrence = ReminderRecurrence.ONCE,
                time24h = timeStr,
                enabled = true,
                notes = "Silent notification in ${params.delayMinutes}m",
                triggerAtMs = triggerAt
            )
        } else if (params.time24h.matches(Regex("\\d{1,2}:\\d{2}"))) {
            val normalizedTime = normalizeTime24h(params.time24h)
            ReminderItem(
                id = UUID.randomUUID().toString(),
                title = title,
                category = category,
                recurrence = ReminderRecurrence.DAILY,
                time24h = normalizedTime,
                enabled = true,
                notes = "Daily at $normalizedTime • Silent"
            )
        } else if (category == ReminderCategory.WATER) {
            ReminderItem(
                id = UUID.randomUUID().toString(),
                title = title,
                category = ReminderCategory.WATER,
                recurrence = ReminderRecurrence.INTERVAL,
                intervalHours = 2,
                startHour = 9,
                endHour = 22,
                enabled = true,
                notes = "Every 2 hrs • 9 AM - 10 PM"
            )
        } else {
            val triggerAt = now + 30 * 60_000L
            val timeStr = SimpleDateFormat("HH:mm", Locale.US).format(Date(triggerAt))
            ReminderItem(
                id = UUID.randomUUID().toString(),
                title = title,
                category = category,
                recurrence = ReminderRecurrence.ONCE,
                time24h = timeStr,
                enabled = true,
                notes = "Silent notification at $timeStr",
                triggerAtMs = triggerAt
            )
        }

        onSaveReminder(item)
        return ActionExecutionOutcome.Executed(
            badge = "✓ Silent Reminder Set: $title",
            detail = item.notes
        )
    }

    private fun handleSetAlarm(params: BmActionParams): ActionExecutionOutcome {
        val parts = params.time24h.trim().split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 7
        val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val label = params.reminderTitle.ifBlank { "BM Alarm" }

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            val hh = hour.toString().padStart(2, '0')
            val mm = minute.toString().padStart(2, '0')
            ActionExecutionOutcome.Executed("✓ Alarm set for $hh:$mm", label)
        } catch (_: Exception) {
            ActionExecutionOutcome.Executed("⚠ No clock app available", "")
        }
    }

    private fun handleSetTimer(params: BmActionParams): ActionExecutionOutcome {
        val minutes = params.durationMinutes.coerceAtLeast(1)
        val seconds = minutes * 60
        val label = params.reminderTitle.ifBlank { "BM Timer" }

        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ActionExecutionOutcome.Executed("✓ Timer set for ${minutes}m", label)
        } catch (_: Exception) {
            ActionExecutionOutcome.Executed("⚠ No timer app available", "")
        }
    }

    private fun handleToggleFlashlight(stateRaw: String): ActionExecutionOutcome {
        val turnOn = !stateRaw.trim().equals("OFF", ignoreCase = true)
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val torchCameraId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (torchCameraId != null) {
                cm.setTorchMode(torchCameraId, turnOn)
                ActionExecutionOutcome.Executed(
                    badge = if (turnOn) "✓ Flashlight ON" else "✓ Flashlight OFF",
                    detail = ""
                )
            } else {
                ActionExecutionOutcome.Executed("⚠ No flashlight hardware", "")
            }
        } catch (e: Exception) {
            ActionExecutionOutcome.Executed("⚠ Flashlight failed", e.localizedMessage ?: "")
        }
    }

    private fun handleWebSearch(query: String): ActionExecutionOutcome {
        val q = query.trim()
        if (q.isBlank()) return ActionExecutionOutcome.Executed("⚠ Empty search query", "")
        val url = "https://www.google.com/search?q=${Uri.encode(q)}"
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ActionExecutionOutcome.Executed("✓ Searching: $q", url)
        } catch (_: Exception) {
            ActionExecutionOutcome.Executed("⚠ Browser unavailable", "")
        }
    }

    private fun handleMapsNavigate(query: String): ActionExecutionOutcome {
        val q = query.trim()
        if (q.isBlank()) return ActionExecutionOutcome.Executed("⚠ Destination missing", "")
        return try {
            val navIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=${Uri.encode(q)}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(navIntent)
            ActionExecutionOutcome.Executed("✓ Navigating to $q", "")
        } catch (_: Exception) {
            try {
                val geoIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("geo:0,0?q=${Uri.encode(q)}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(geoIntent)
                ActionExecutionOutcome.Executed("✓ Maps: $q", "")
            } catch (_: Exception) {
                ActionExecutionOutcome.Executed("⚠ Maps unavailable", "")
            }
        }
    }

    private fun queryContacts(nameQuery: String): List<ContactCandidate> {
        val results = linkedMapOf<String, ContactCandidate>()
        val cleanQuery = nameQuery.trim()
        if (cleanQuery.isBlank()) return emptyList()

        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%$cleanQuery%")

        try {
            context.contentResolver.query(
                uri,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && results.size < 10) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty().trim() else ""
                    val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty().trim() else ""
                    if (name.isNotBlank() && num.isNotBlank()) {
                        val normalizedDigits = num.filter { it.isDigit() }.takeLast(10)
                        val dedupeKey = "${name.lowercase(Locale.US)}|$normalizedDigits"
                        if (!results.containsKey(dedupeKey)) {
                            results[dedupeKey] = ContactCandidate(name = name, phoneNumber = num)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return results.values.toList()
    }

    private fun resolvePhoneFromMemory(alias: String, facts: List<MemoryFact>): String? {
        val needle = alias.lowercase(Locale.US)
        val phoneRegex = Regex("(\\+?\\d[\\d\\s-]{8,14}\\d)")
        for (fact in facts) {
            val lower = fact.fact.lowercase(Locale.US)
            if (lower.contains(needle)) {
                val match = phoneRegex.find(fact.fact)?.value?.replace(Regex("[\\s-]"), "")
                if (!match.isNullOrBlank() && match.count { it.isDigit() } >= 10) {
                    return match
                }
            }
        }
        return null
    }

    private fun resolveAliasFromMemory(alias: String, facts: List<MemoryFact>): String? {
        val needle = alias.lowercase(Locale.US)
        for (fact in facts) {
            val lower = fact.fact.lowercase(Locale.US)
            if (lower.contains(needle)) {
                val sep = when {
                    fact.fact.contains("=") -> fact.fact.substringAfter("=")
                    fact.fact.contains(":") -> fact.fact.substringAfter(":")
                    else -> ""
                }.trim()
                if (sep.isNotBlank() && sep.count { it.isDigit() } < 7) {
                    return sep
                }
            }
        }
        return null
    }

    private fun normalizeTime24h(raw: String): String {
        val parts = raw.trim().split(":")
        val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 9
        val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        return "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun isPackageInstalled(pkg: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val MIME_WHATSAPP_VOICE = "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
        private const val MIME_WHATSAPP_VIDEO = "vnd.android.cursor.item/vnd.com.whatsapp.video.call"
    }
}
