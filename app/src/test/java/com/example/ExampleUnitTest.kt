package com.example

import com.example.ai.BmAiEngine
import com.example.ai.LocalEmbeddedLlmEngine
import com.example.ai.OfflineCommandRouter
import com.example.ai.OfflineRouteOutcome
import com.example.data.AiRoutingMode
import com.example.data.ApiKeyEntry
import com.example.data.BlockedWebsiteRule
import com.example.data.BlockedWebsitesStore
import com.example.data.BmActionParams
import com.example.data.BmActionStep
import com.example.data.BmActionType
import com.example.data.BmAppData
import com.example.data.BmParsedResponse
import com.example.data.DeviceLiveContext
import com.example.data.KeyStatus
import com.example.data.MemoryFact
import com.example.data.ReminderCategory
import com.example.data.ReminderItem
import com.example.data.ReminderRecurrence
import com.example.reminders.ReminderScheduler
import com.example.voice.BMWakeWordService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        assertEquals(BmActionType.BLOCK_WEBSITE, BmActionType.fromRaw("block_website"))
        assertEquals(BmActionType.UNBLOCK_WEBSITE, BmActionType.fromRaw("unblock_website"))
        assertEquals(BmActionType.NONE, BmActionType.fromRaw("UNKNOWN_ACTION"))
        assertEquals(ReminderCategory.WATER, ReminderCategory.fromRaw("water"))
        assertEquals(ReminderRecurrence.INTERVAL, ReminderRecurrence.fromRaw("interval"))
        assertEquals(AiRoutingMode.LOCAL_FIRST, AiRoutingMode.fromRaw("local_first"))
    }

    @Test
    fun `parsed response effectiveSteps supports multi-action chain and single fallback`() {
        val chained = BmParsedResponse(
            thought = "User wants both WhatsApp and reminder.",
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
    fun `offline command router parses hinglish, web guard, and whatsapp call commands`() {
        val call = OfflineCommandRouter.parse("Call Papa")
        assertTrue(call is OfflineRouteOutcome.ActionCommand)
        assertEquals(BmActionType.CALL_CONTACT, (call as OfflineRouteOutcome.ActionCommand).parsed.action)
        assertEquals("Papa", call.parsed.params.contactName)
        assertEquals("SIM", call.parsed.params.callType)

        val waVideo = OfflineCommandRouter.parse("WhatsApp video call Papa")
        assertTrue(waVideo is OfflineRouteOutcome.ActionCommand)
        assertEquals(BmActionType.CALL_CONTACT, (waVideo as OfflineRouteOutcome.ActionCommand).parsed.action)
        assertEquals("WHATSAPP_VIDEO", waVideo.parsed.params.callType)
        assertEquals("Papa", waVideo.parsed.params.contactName)

        val blockSite = OfflineCommandRouter.parse("Block instagram.com")
        assertTrue(blockSite is OfflineRouteOutcome.ActionCommand)
        assertEquals(BmActionType.BLOCK_WEBSITE, (blockSite as OfflineRouteOutcome.ActionCommand).parsed.action)
        assertEquals("instagram.com", blockSite.parsed.params.domain)

        val tempUnblock = OfflineCommandRouter.parse("instagram.com 10 min ke liye unblock kar")
        assertTrue(tempUnblock is OfflineRouteOutcome.ActionCommand)
        assertEquals(BmActionType.UNBLOCK_WEBSITE, (tempUnblock as OfflineRouteOutcome.ActionCommand).parsed.action)
        assertEquals("instagram.com", tempUnblock.parsed.params.domain)
        assertEquals(10, tempUnblock.parsed.params.durationMinutes)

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
    fun `web guard matches root domain and subdomains and respects temp unlock`() {
        val now = 1_700_000_000_000L
        val rules = listOf(
            BlockedWebsiteRule(domain = "instagram.com", tempUnlockUntilMillis = 0L),
            BlockedWebsiteRule(domain = "reddit.com", tempUnlockUntilMillis = now + 600_000L)
        )

        assertNotNull(BlockedWebsitesStore.matchBlockedUrl("instagram.com/reels", rules, now))
        assertNotNull(BlockedWebsitesStore.matchBlockedUrl("https://m.instagram.com/explore", rules, now))
        assertNotNull(BlockedWebsitesStore.matchBlockedUrl("www.instagram.com", rules, now))
        assertNull(BlockedWebsitesStore.matchBlockedUrl("notinstagram.com", rules, now))
        assertNull(BlockedWebsitesStore.matchBlockedUrl("https://www.google.com/search?q=kotlin", rules, now))
        // Temp unlock active on reddit.com
        assertNull(BlockedWebsitesStore.matchBlockedUrl("old.reddit.com/r/android", rules, now))
        // Expired temp unlock enforces block again
        assertNotNull(BlockedWebsitesStore.matchBlockedUrl("old.reddit.com/r/android", rules, now + 700_000L))
    }

    @Test
    fun `jarvis prompt includes live context, memory, blocked domains, and schema fields`() {
        val engine = BmAiEngine()
        val liveCtx = DeviceLiveContext(
            dateTimeLabel = "Wednesday, 16 Dec 2026, 07:30",
            batteryPercent = 82,
            isCharging = true,
            waterToday = 4,
            waterGoal = 8,
            blockedDomains = listOf("instagram.com")
        )
        val prompt = engine.buildJarvisSystemPrompt(
            memoryFacts = listOf(MemoryFact("1", "Papa = +919876543210")),
            liveContext = liveCtx
        )
        assertTrue(prompt.contains("82% (Charging)"))
        assertTrue(prompt.contains("4/8 glasses today"))
        assertTrue(prompt.contains("instagram.com"))
        assertTrue(prompt.contains("call_type"))
        assertTrue(prompt.contains("BLOCK_WEBSITE"))
    }

    @Test
    fun `wake word matcher extracts trigger and optional trailing command`() {
        val bare = BMWakeWordService.extractWakeMatch("Hey BM")
        assertNotNull(bare)
        assertEquals("", bare!!.trailingCommand)

        val direct = BMWakeWordService.extractWakeMatch("Hey BM flashlight on")
        assertNotNull(direct)
        assertEquals("flashlight on", direct!!.trailingCommand)

        val hinglish = BMWakeWordService.extractWakeMatch("BM sun papa ko call karo")
        assertNotNull(hinglish)
        assertEquals("papa ko call karo", hinglish!!.trailingCommand)

        assertNull(BMWakeWordService.extractWakeMatch("Open YouTube"))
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

    @Test
    fun `gemma 4 thinking tag stripper removes reasoning blocks and preserves json`() {
        val rawPipe = """
            <|think|>User wants to call Papa on WhatsApp video.<|end_thought|>
            {"thought":"WA video call","speak":"Papa ko call laga rahi hoon.","action":"CALL_CONTACT"}
        """.trimIndent()
        val strippedPipe = LocalEmbeddedLlmEngine.stripThinkingTags(rawPipe)
        assertTrue(strippedPipe.startsWith("{"))
        assertTrue(!strippedPipe.contains("<|think|>"))

        val rawXml = "<thought>Internal check</thought>\n{\"speak\":\"Done\"}"
        val strippedXml = LocalEmbeddedLlmEngine.stripThinkingTags(rawXml)
        assertEquals("{\"speak\":\"Done\"}", strippedXml)

        assertEquals("bm_gemma4_model.litertlm", LocalEmbeddedLlmEngine.MODEL_FILENAME)
        assertEquals(false, BmAppData().localLlmUseGpu)
    }
}
