package cn.ppps.forwarder.utils.sender

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NotificationDisplayFormatterTest {

    @Test
    fun normalTitleAndText() {
        assertEquals(
            NotificationDisplay("WeChat｜Alice", "Are you free tonight?"),
            format(title = "Alice", text = "Are you free tonight?"),
        )
    }

    @Test
    fun missingTitleUsesAppName() {
        assertEquals(
            NotificationDisplay("WeChat", "Are you free tonight?"),
            format(title = "  ", text = "Are you free tonight?"),
        )
    }

    @Test
    fun missingTextUsesBigText() {
        assertEquals(
            "Expanded notification",
            format(title = "Update", text = "", bigText = "Expanded notification").body,
        )
    }

    @Test
    fun duplicateTitleAndTextDoesNotRepeatBody() {
        assertEquals("", format(title = "Payment received", text = "Payment received").body)
    }

    @Test
    fun duplicateTextAndBigTextAppearsOnce() {
        assertEquals(
            "One body",
            format(title = "Update", text = "One body", bigText = "One body").body,
        )
    }

    @Test
    fun allEmptyUsesReadableFallbacks() {
        val display = NotificationDisplayFormatter.format(
            source = source(appName = " ", title = null, text = null, bigText = "null"),
            fallbackAppName = DEFAULT_APP,
        )

        assertEquals(NotificationDisplay(DEFAULT_APP, ""), display)
    }

    @Test
    fun packageAndUidStayInternalAndUnchangedForMatching() {
        val source = source(title = "Order shipped", text = "Arrives tomorrow")
        val display = NotificationDisplayFormatter.format(source, DEFAULT_APP)

        assertEquals("com.example.internal", source.packageName)
        assertEquals(10301, source.uid)
        assertFalse(display.title.contains(source.packageName))
        assertFalse(display.body.contains(source.packageName))
        assertFalse(display.title.contains(source.uid.toString()))
        assertFalse(display.body.contains(source.uid.toString()))
    }

    @Test
    fun customTemplatesKeepPriority() {
        val display = NotificationDisplayFormatter.resolve(
            source = source(title = "Default title", text = "Default body"),
            fallbackAppName = DEFAULT_APP,
            titleTemplate = "custom title template",
            ruleBodyTemplate = "rule body template",
            globalBodyTemplateEnabled = true,
            globalBodyTemplate = "global body template",
            renderTitleTemplate = { "rendered: $it" },
            renderBodyTemplate = { "rendered: $it" },
        )

        assertEquals("rendered: custom title template", display.title)
        assertEquals("rendered: rule body template", display.body)
    }

    @Test
    fun whitespaceAndRepeatedLinesAreNormalized() {
        assertEquals(
            "Line one\nLine two",
            format(title = "Update", text = "  Line   one \nLine   one\n\n Line two  ").body,
        )
    }

    private fun format(title: String?, text: String?, bigText: String? = null) =
        NotificationDisplayFormatter.format(source(title = title, text = text, bigText = bigText), DEFAULT_APP)

    private fun source(
        appName: String = "WeChat",
        title: String?,
        text: String?,
        bigText: String? = null,
    ) = NotificationDisplaySource(
        appName = appName,
        packageName = "com.example.internal",
        uid = 10301,
        notificationTitle = title,
        text = text,
        bigText = bigText,
    )

    private companion object {
        const val DEFAULT_APP = "App notification"
    }
}
