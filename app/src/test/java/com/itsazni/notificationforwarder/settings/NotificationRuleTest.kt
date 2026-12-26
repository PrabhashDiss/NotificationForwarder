package com.itsazni.notificationforwarder.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NotificationRuleTest {
    private val rules = """
        ignore: package=android; title=wireless debugging*

        ignore: package=com.samsung.android.incallui; in_call=true
    """.trimIndent()

    private fun isBlocked(packageName: String, title: String, inCall: Boolean = false): Boolean {
        val fields = mapOf(
            NotificationRule.PACKAGE to packageName,
            NotificationRule.APP to "",
            NotificationRule.TITLE to title,
            NotificationRule.TEXT to "",
            NotificationRule.IN_CALL to inCall.toString()
        )
        return NotificationRule.actionFor(rules, fields) == NotificationRule.Action.IGNORE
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
        listOf("ignore: android", "ignore: titel=Wireless", "ignore: package=android;").forEach { line ->
            assertThrows(line, IllegalArgumentException::class.java) { NotificationRule.parseAll(line) }
        }
    }
}
