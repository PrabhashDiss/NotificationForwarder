package com.itsazni.notificationforwarder.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BlockRuleTest {
    private val rules = """
        package=android; title=wireless debugging*

        package=com.samsung.android.incallui; in_call=true
    """.trimIndent()

    private fun isBlocked(packageName: String, title: String, inCall: Boolean = false): Boolean {
        val fields = mapOf(
            BlockRule.PACKAGE to packageName,
            BlockRule.APP to "",
            BlockRule.TITLE to title,
            BlockRule.TEXT to "",
            BlockRule.IN_CALL to inCall.toString()
        )
        return BlockRule.parseAll(rules).any { it.matches(fields) }
    }

    @Test
    fun blocksOnlyWhenEveryConditionOfOneRuleMatches() {
        assertEquals(true, isBlocked("android", "Wireless debugging connected"))
        assertEquals(false, isBlocked("android", "USB debugging connected"))
        assertEquals(false, isBlocked("com.android.settings", "Wireless debugging connected"))
        assertEquals(true, isBlocked("com.samsung.android.incallui", "Mum", inCall = true))
        assertEquals(false, isBlocked("com.samsung.android.incallui", "Mum", inCall = false))
        assertEquals(false, isBlocked("com.truecaller", "Mum", inCall = true))
    }

    @Test
    fun rejectsLinesThatAreNotRules() {
        listOf("android", "titel=Wireless", "package=android;").forEach { line ->
            assertThrows(line, IllegalArgumentException::class.java) { BlockRule.parseAll(line) }
        }
    }
}
