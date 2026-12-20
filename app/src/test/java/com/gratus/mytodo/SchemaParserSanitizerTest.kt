/*
 * MustDO
 * Copyright (C) 2026 spewedprojects <rkharat98@live.com>
 */

package com.gratus.mytodo

import com.gratus.mytodo.ai.engine.SchemaParserEngine
import com.gratus.mytodo.ai.engine.TaskSchemaGbnf
import com.gratus.mytodo.ai.engine.VoiceTaskSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class SchemaParserSanitizerTest {

    @Test
    fun schemaParser_parsesMultiTaskJsonAndSanitizesFields() {
        val parser = SchemaParserEngine()
        val json = """
            {
              "tasks": [
                {
                  "title": "  Buy groceries  ",
                  "description": "Get fresh veggies",
                  "date": "2026-12-21",
                  "time": "18:00",
                  "reminder_type": "notification",
                  "priority": 2,
                  "category": "errands",
                  "subtasks": ["Milk", "Milk", "Eggs", " "]
                },
                {
                  "title": "Wake up for flight",
                  "description": "",
                  "date": "2026-02-30",
                  "time": "05:30",
                  "reminder_type": "alarm",
                  "priority": 99,
                  "category": "UnknownCat",
                  "subtasks": []
                },
                {
                  "title": "   ",
                  "description": "Empty title should be filtered",
                  "date": "2026-12-21",
                  "time": null,
                  "reminder_type": "notification",
                  "priority": 3,
                  "category": null,
                  "subtasks": []
                }
              ]
            }
        """.trimIndent()

        val parsed = parser.parseJson(json)
        assertNotNull(parsed)

        val zone = ZoneId.of("Asia/Kolkata")
        val drafts = VoiceTaskSanitizer.sanitize(
            response = parsed!!,
            defaultDateStr = "2026-12-20",
            defaultPriority = 3,
            allowedCategories = listOf("Personal", "Work", "Errands", "Health"),
            autoAssignCategory = true,
            zoneId = zone
        )

        assertEquals(2, drafts.size)

        val groceries = drafts[0]
        assertEquals("Buy groceries", groceries.title)
        assertEquals("2026-12-21", groceries.dateAdded)
        assertNotNull(groceries.reminderTimeMillis)
        assertEquals("notification", groceries.reminderType)
        assertEquals(2, groceries.priority)
        assertEquals("Errands", groceries.category)
        assertEquals(listOf("Milk", "Eggs"), groceries.subTasks)

        val flight = drafts[1]
        assertEquals("Wake up for flight", flight.title)
        assertEquals("2026-12-20", flight.dateAdded) // invalid date fell back cleanly
        assertEquals("alarm", flight.reminderType)
        assertEquals(4, flight.priority) // clamped to 4
        assertNull(flight.category) // unknown category dropped
    }

    @Test
    fun buildGrammar_respectsAutoAssignCategoryFlag() {
        val withCategories = TaskSchemaGbnf.buildGrammar(listOf("Work", "Personal"), autoAssignCategory = true)
        assertTrue(withCategories.contains("\"\\\"Work\\\"\""))
        assertTrue(withCategories.contains("\"\\\"Personal\\\"\""))

        val disabled = TaskSchemaGbnf.buildGrammar(listOf("Work", "Personal"), autoAssignCategory = false)
        assertTrue(disabled.contains("category-value ::= \"null\" ws"))
    }

    @Test
    fun buildChatMlPrompt_containsRelativeDateAnchorsAndHinglishHints() {
        val now = LocalDateTime.of(2026, 12, 20, 21, 15)
        val prompt = SchemaParserEngine.buildChatMlPrompt(
            transcript = "Kal shaam ko 6 baje gym jaana hai",
            now = now,
            defaultDateStr = "2026-12-20",
            defaultPriority = 2,
            allowedCategories = listOf("Personal", "Health"),
            autoAssignCategory = true
        )

        assertTrue(prompt.contains("<|im_start|>system"))
        assertTrue(prompt.contains("tomorrow / kal = 2026-12-21"))
        assertTrue(prompt.contains("day after tomorrow / parso = 2026-12-22"))
        assertTrue(prompt.contains("shaam ko 6 baje"))
        assertTrue(prompt.contains("10:30 PM"))
        assertTrue(prompt.contains("Feed the society dogs and cats"))
        assertTrue(prompt.contains("Allowed categories: Personal, Health"))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))
    }

    @Test
    fun sanitize_normalizesImperativeTitleAndExtractsFallback12hTime() {
        val parser = SchemaParserEngine()
        val json = """
            {
              "tasks": [
                {
                  "title": "I need to feed the society dogs and cats",
                  "description": "At 10:30 PM near the main gate",
                  "date": "2026-12-20",
                  "time": null,
                  "reminder_type": "notification",
                  "priority": 2,
                  "category": "Personal",
                  "subtasks": []
                }
              ]
            }
        """.trimIndent()

        val zone = ZoneId.of("Asia/Kolkata")
        val drafts = VoiceTaskSanitizer.sanitize(
            response = parser.parseJson(json)!!,
            defaultDateStr = "2026-12-20",
            defaultPriority = 2,
            allowedCategories = listOf("Personal"),
            autoAssignCategory = true,
            zoneId = zone
        )

        assertEquals(1, drafts.size)
        assertEquals("Feed the society dogs and cats", drafts[0].title)
        assertNotNull(drafts[0].reminderTimeMillis)
        val localTime = Instant.ofEpochMilli(drafts[0].reminderTimeMillis!!).atZone(zone).toLocalTime()
        assertEquals(LocalTime.of(22, 30), localTime)
    }

    @Test
    fun sanitize_stripsStackedPrefixesWithoutDamagingNormalWords() {
        assertEquals(
            "Pay electricity bill",
            VoiceTaskSanitizer.normalizeImperativeTitle("Hey, remind me that I need to pay electricity bill.")
        )
        assertEquals(
            "Today call the plumber",
            VoiceTaskSanitizer.normalizeImperativeTitle("Today call the plumber")
        )
        assertEquals(
            "Tomorrow buy milk",
            VoiceTaskSanitizer.normalizeImperativeTitle("Tomorrow buy milk")
        )
    }

    @Test
    fun extractFallbackTime_supports12h24hAndHinglish() {
        assertEquals(LocalTime.of(22, 30), VoiceTaskSanitizer.extractFallbackTime(listOf("at 10:30 PM")))
        assertEquals(LocalTime.of(0, 0), VoiceTaskSanitizer.extractFallbackTime(listOf("12:00 AM")))
        assertEquals(LocalTime.of(12, 30), VoiceTaskSanitizer.extractFallbackTime(listOf("12:30 p.m.")))
        assertEquals(LocalTime.of(18, 0), VoiceTaskSanitizer.extractFallbackTime(listOf("shaam ko 6 baje")))
        assertEquals(LocalTime.of(9, 30), VoiceTaskSanitizer.extractFallbackTime(listOf("subah 9:30 baje")))
        assertEquals(LocalTime.of(14, 0), VoiceTaskSanitizer.extractFallbackTime(listOf("dopahar 2 baje")))
        assertEquals(LocalTime.of(22, 0), VoiceTaskSanitizer.extractFallbackTime(listOf("raat 10 baje")))
        assertEquals(LocalTime.of(19, 45), VoiceTaskSanitizer.extractFallbackTime(listOf("meeting at 19:45")))
        assertNull(VoiceTaskSanitizer.extractFallbackTime(listOf("buy 2 packets of milk")))
    }

    @Test
    fun sanitize_usesTranscriptFallbackOnlyForSingleTask() {
        val parser = SchemaParserEngine()
        val singleJson = """{"tasks":[{"title":"Feed cats","description":"","date":"2026-12-20","time":null,"reminder_type":"notification","priority":2,"category":null,"subtasks":[]}]}"""
        val multiJson = """{"tasks":[{"title":"Feed cats","description":"","date":"2026-12-20","time":null,"reminder_type":"notification","priority":2,"category":null,"subtasks":[]},{"title":"Read book","description":"","date":"2026-12-20","time":null,"reminder_type":"notification","priority":3,"category":null,"subtasks":[]}]}"""
        val zone = ZoneId.of("Asia/Kolkata")

        val singleDrafts = VoiceTaskSanitizer.sanitize(
            response = parser.parseJson(singleJson)!!,
            defaultDateStr = "2026-12-20",
            defaultPriority = 2,
            allowedCategories = emptyList(),
            autoAssignCategory = false,
            zoneId = zone,
            rawTranscript = "I need to feed cats at 10:30 PM"
        )
        assertNotNull(singleDrafts[0].reminderTimeMillis)

        val multiDrafts = VoiceTaskSanitizer.sanitize(
            response = parser.parseJson(multiJson)!!,
            defaultDateStr = "2026-12-20",
            defaultPriority = 2,
            allowedCategories = emptyList(),
            autoAssignCategory = false,
            zoneId = zone,
            rawTranscript = "Feed cats at 10:30 PM and read book"
        )
        assertNull(multiDrafts[0].reminderTimeMillis)
        assertNull(multiDrafts[1].reminderTimeMillis)
    }

    @Test
    fun buildChatMlPrompt_appendsTruncatedCustomInstructions() {
        val longCustom = "A".repeat(700)
        val prompt = SchemaParserEngine.buildChatMlPrompt(
            transcript = "Take meds",
            now = LocalDateTime.of(2026, 12, 20, 21, 15),
            defaultDateStr = "2026-12-20",
            defaultPriority = 2,
            allowedCategories = listOf("Health"),
            autoAssignCategory = true,
            customPromptInstructions = longCustom
        )
        assertTrue(prompt.contains("Extra user preferences:"))
        assertTrue(prompt.contains("A".repeat(500)))
        assertTrue(!prompt.contains("A".repeat(501)))
    }
}
