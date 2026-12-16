package com.example

import com.example.ai.OfflineCommandRouter
import com.example.ai.OfflineRouteOutcome
import com.example.data.ApiKeyEntry
import com.example.data.BmActionParams
import com.example.data.BmActionStep
import com.example.data.BmActionType
import com.example.data.BmAppData
import com.example.data.BmParsedResponse
import com.example.data.KeyStatus
import com.example.data.ReminderCategory
import com.example.data.ReminderItem
import com.example.data.ReminderRecurrence
import com.example.reminders.ReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `api key masking and effective status work accurately`() {
        val entry = ApiKeyEntry(id = "1", label = "Key 1", key = "AIzaSyD4ExampleKey1234")
        assertTrue(entry.masked().startsWith("AIzaSyD4"))
        assertTrue(entry.masked().endsWith("1234"))
        assertEquals(KeyStatus.ACTIVE, entry.effectiveStatus(isActiveIndex = true, nowMs = 1000L))
        assertEquals(KeyStatus.STANDBY, entry.effectiveStatus(isActiveIndex = false, nowMs = 1000L))

        val cooling = entry.copy(cooldownUntilMs = 60_000L)
        assertEquals(KeyStatus.COOLDOWN, cooling.effectiveStatus(isActiveIndex = true, nowMs = 1000L))

        val failed = entry.copy(failedPermanently = true)
        assertEquals(KeyStatus.FAILED, failed.effectiveStatus(isActiveIndex = true, nowMs = 1000L))
    }

    @Test
    fun `enum parsers handle valid and fallback values`() {
        assertEquals(BmActionType.SEND_WHATSAPP, BmActionType.fromRaw("send_whatsapp"))
        assertEquals(BmActionType.NONE, BmActionType.fromRaw("UNKNOWN_ACTION"))
        assertEquals(ReminderCategory.WATER, ReminderCategory.fromRaw("water"))
        assertEquals(ReminderRecurrence.INTERVAL, ReminderRecurrence.fromRaw("interval"))
    }

    @Test
    fun `parsed response effectiveSteps supports multi-action chain and single fallback`() {
        val chained = BmParsedResponse(
            speak = "Dono kaam kar diye.",
            actions = listOf(
                BmActionStep(BmActionType.SEND_WHATSAPP, BmActionParams(contactName = "Papa", message = "Aa raha hu")),
                BmActionStep(BmActionType.SET_REMINDER, BmActionParams(reminderTitle = "Drink Water", delayMinutes = 30))
            )
        )
        assertEquals(2, chained.effectiveSteps().size)

        val single = BmParsedResponse(
            speak = "Calling Rahul",
            action = BmActionType.CALL_CONTACT,
            params = BmActionParams(contactName = "Rahul")
        )
        assertEquals(1, single.effectiveSteps().size)
        assertEquals(BmActionType.CALL_CONTACT, single.effectiveSteps().first().action)
    }

    @Test
    fun `offline command router parses hinglish and english device commands`() {
        val call = OfflineCommandRouter.parse("Call Papa")
        assertTrue(call is OfflineRouteOutcome.ActionCommand)
        assertEquals(BmActionType.CALL_CONTACT, (call as OfflineRouteOutcome.ActionCommand).parsed.action)
        assertEquals("Papa", call.parsed.params.contactName)

        val yt = OfflineCommandRouter.parse("youtube pe lofi beats")
        assertTrue(yt is OfflineRouteOutcome.ActionCommand)
        assertEquals(BmActionType.OPEN_YOUTUBE, (yt as OfflineRouteOutcome.ActionCommand).parsed.action)
        assertEquals("lofi beats", yt.parsed.params.query)

        val torch = OfflineCommandRouter.parse("flashlight off")
        assertEquals("OFF", (torch as OfflineRouteOutcome.ActionCommand).parsed.params.state)

        val timer = OfflineCommandRouter.parse("timer 12 min")
        assertEquals(12, (timer as OfflineRouteOutcome.ActionCommand).parsed.params.durationMinutes)

        assertTrue(OfflineCommandRouter.parse("paani pi liya") is OfflineRouteOutcome.WaterIncrement)
        assertTrue(OfflineCommandRouter.parse("Aaj ka plan bata") is OfflineRouteOutcome.DailySummary)
    }

    @Test
    fun `reminder scheduler computes daily summary counts and countdown`() {
        val now = 1_700_000_000_000L
        val appData = BmAppData(
            waterGlassesToday = 5,
            waterGoalGlasses = 8,
            reminders = listOf(
                ReminderItem(
                    id = "r1",
                    title = "Lunch",
                    category = ReminderCategory.DIET,
                    recurrence = ReminderRecurrence.DAILY,
                    time24h = "13:30",
                    enabled = true
                ),
                ReminderItem(
                    id = "r2",
                    title = "Study Block",
                    category = ReminderCategory.STUDY,
                    recurrence = ReminderRecurrence.DAILY,
                    time24h = "16:00",
                    enabled = true
                )
            )
        )
        val summary = ReminderScheduler.computeDailySummary(appData, now)
        assertEquals(5, summary.waterGlasses)
        assertEquals(1, summary.activeDietCount)
        assertEquals(1, summary.activeStudyCount)
        assertTrue(summary.nextReminderTitle != null)
        assertTrue(summary.nextReminderCountdown != null)
    }
}
