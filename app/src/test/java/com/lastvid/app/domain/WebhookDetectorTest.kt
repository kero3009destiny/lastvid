package com.lastvid.app.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebhookDetectorTest {

    @Test
    fun `detects valid discord webhook URLs`() {
        assertTrue(WebhookDetector.isDiscordWebhook("https://discord.com/api/webhooks/123456789/abcDEF_123-xyz"))
        assertTrue(WebhookDetector.isDiscordWebhook("https://discordapp.com/api/webhooks/123456789/token"))
        assertTrue(WebhookDetector.isDiscordWebhook("https://canary.discord.com/api/v10/webhooks/123456789/token"))
        assertTrue(WebhookDetector.isDiscordWebhook("https://ptb.discord.com/api/webhooks/123456789/token?wait=true"))
        assertTrue(WebhookDetector.isDiscordWebhook("  https://discord.com/api/webhooks/1/abc/  "))
    }

    @Test
    fun `rejects non-discord URLs`() {
        assertFalse(WebhookDetector.isDiscordWebhook(""))
        assertFalse(WebhookDetector.isDiscordWebhook("https://hooks.slack.com/services/T00/B00/XXX"))
        assertFalse(WebhookDetector.isDiscordWebhook("https://example.com/webhook"))
        assertFalse(WebhookDetector.isDiscordWebhook("https://discord.com/channels/123/456"))
        assertFalse(WebhookDetector.isDiscordWebhook("https://evil-discord.com/api/webhooks/123/abc"))
    }
}
