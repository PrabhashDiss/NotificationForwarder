package com.itsazni.notificationforwarder.settings

/**
 * One line of the block rules, such as `package=android; title=Wireless debugging*`.
 * A notification is blocked when every condition on the line matches.
 */
class BlockRule private constructor(private val conditions: Map<String, Regex>) {
    fun matches(fields: Map<String, String>): Boolean {
        return conditions.all { (field, pattern) -> pattern.matches(fields.getValue(field).trim()) }
    }

    companion object {
        const val PACKAGE = "package"
        const val APP = "app"
        const val TITLE = "title"
        const val TEXT = "text"
        const val IN_CALL = "in_call"
        val FIELDS = listOf(PACKAGE, APP, TITLE, TEXT, IN_CALL)

        /** Throws [IllegalArgumentException] naming the first line that is not a valid rule. */
        fun parseAll(raw: String): List<BlockRule> {
            return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.map(::parse)
        }

        private fun parse(line: String): BlockRule {
            val conditions = line.split(';').associate { condition ->
                val field = condition.substringBefore('=').trim().lowercase()
                require('=' in condition && field in FIELDS) { "Invalid block rule: $line" }
                field to toPattern(condition.substringAfter('=').trim())
            }
            return BlockRule(conditions)
        }

        private fun toPattern(value: String): Regex {
            return Regex(
                value.split('*').joinToString(".*") { Regex.escape(it) },
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
        }
    }
}
