package com.itsazni.notificationforwarder.settings

class NotificationRule private constructor(val action: Action, private val conditions: List<Condition>) {
    enum class Action { IGNORE, DISMISS, FORWARD }

    private data class Condition(val field: String, val pattern: Regex, val negated: Boolean)

    private fun matches(fields: Map<String, String>): Boolean {
        return conditions.all { (field, pattern, negated) ->
            pattern.matches(fields[field].orEmpty().trim()) != negated
        }
    }

    companion object {
        const val PACKAGE = "package"
        const val APP = "app"
        const val TITLE = "title"
        const val TEXT = "text"
        const val IN_CALL = "in_call"
        const val ONGOING = "ongoing"
        const val CLEARABLE = "clearable"
        const val CATEGORY = "category"
        const val CHANNEL = "channel"
        const val IMPORTANCE = "importance"
        val FIELDS = listOf(
            PACKAGE,
            APP,
            TITLE,
            TEXT,
            IN_CALL,
            ONGOING,
            CLEARABLE,
            CATEGORY,
            CHANNEL,
            IMPORTANCE
        )

        fun actionFor(raw: String, fields: Map<String, String>): Action {
            return parseAll(raw).firstOrNull { it.matches(fields) }?.action ?: Action.FORWARD
        }

        /** Throws [IllegalArgumentException] naming the first line that is not a valid rule. */
        fun parseAll(raw: String): List<NotificationRule> {
            return raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.map(::parse)
        }

        private fun parse(line: String): NotificationRule {
            val name = line.substringBefore(':').trim()
            val action = Action.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: throw IllegalArgumentException("Expected ignore:, dismiss: or forward: in $line")
            val body = line.substringAfter(':', "")
            val conditions = body.split(';').map { condition ->
                val key = condition.substringBefore('=').trim().lowercase()
                val negated = key == "package!"
                val field = if (negated) PACKAGE else key
                require('=' in condition && field in FIELDS) { "Invalid notification rule: $line" }
                val value = condition.substringAfter('=').trim()
                val pattern = if (negated) Regex.fromLiteral(value) else toPattern(value)
                Condition(field, pattern, negated)
            }
            return NotificationRule(action, conditions)
        }

        private fun toPattern(value: String): Regex {
            return Regex(
                value.split('*').joinToString(".*") { Regex.escape(it) },
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
        }
    }
}
