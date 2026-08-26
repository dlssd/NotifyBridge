package cn.ppps.forwarder.utils.sender

data class NotificationDisplaySource(
    val appName: String,
    val packageName: String,
    val uid: Int,
    val notificationTitle: String?,
    val text: String?,
    val bigText: String? = null,
)

data class NotificationDisplay(
    val title: String,
    val body: String,
)

/** Builds the user-facing Bark message without changing the source data used by rules. */
object NotificationDisplayFormatter {

    fun resolve(
        source: NotificationDisplaySource,
        fallbackAppName: String,
        titleTemplate: String,
        ruleBodyTemplate: String,
        globalBodyTemplateEnabled: Boolean,
        globalBodyTemplate: String,
        renderTitleTemplate: (String) -> String,
        renderBodyTemplate: (String) -> String,
        transformDefaultTitle: (String) -> String = { it },
        transformDefaultBody: (String) -> String = { it },
    ): NotificationDisplay {
        val defaultDisplay = format(source, fallbackAppName)
        val customBodyTemplate = ruleBodyTemplate.takeIf { it.isNotBlank() }
            ?: globalBodyTemplate.takeIf { globalBodyTemplateEnabled && it.isNotBlank() }

        return NotificationDisplay(
            title = titleTemplate.takeIf { it.isNotBlank() }
                ?.let(renderTitleTemplate)
                ?: transformDefaultTitle(defaultDisplay.title),
            body = customBodyTemplate
                ?.let(renderBodyTemplate)
                ?: transformDefaultBody(defaultDisplay.body),
        )
    }

    fun format(
        source: NotificationDisplaySource,
        fallbackAppName: String,
    ): NotificationDisplay {
        val appName = normalize(source.appName).ifBlank { normalize(fallbackAppName) }
        val notificationTitle = normalize(source.notificationTitle)
        val text = normalize(source.text)
        val bigText = normalize(source.bigText)

        val title = when {
            notificationTitle.isBlank() -> appName
            notificationTitle.equals(appName, ignoreCase = true) -> appName
            else -> "$appName｜$notificationTitle"
        }

        val preferredBody = bigText.ifBlank { text }
        val alternateBody = if (preferredBody == bigText) text else bigText
        val body = when {
            preferredBody.isBlank() -> ""
            !preferredBody.equals(notificationTitle, ignoreCase = true) -> preferredBody
            alternateBody.isNotBlank() && !alternateBody.equals(notificationTitle, ignoreCase = true) -> alternateBody
            else -> ""
        }

        return NotificationDisplay(title = title, body = body)
    }

    private fun normalize(value: String?): String {
        if (value.isNullOrBlank()) return ""

        val normalized = value
            .replace('\u00a0', ' ')
            .lineSequence()
            .map { line -> line.replace(HORIZONTAL_WHITESPACE, " ").trim() }
            .filter { it.isNotEmpty() }
            .fold(mutableListOf<String>()) { lines, line ->
                if (lines.lastOrNull() != line) lines.add(line)
                lines
            }
            .joinToString("\n")

        return normalized.takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()
    }

    private val HORIZONTAL_WHITESPACE = Regex("[\\t\\x0B\\f ]+")
}
