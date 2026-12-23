package com.lastvid.app.domain

object WebhookDetector {
    private val DISCORD_WEBHOOK_REGEX = Regex(
        pattern = """^https?://((ptb|canary)\.)?(discord|discordapp)\.com/api(/v\d+)?/webhooks/\d+/[^/\s]+/?(\?.*)?$""",
        option = RegexOption.IGNORE_CASE
    )

    fun isDiscordWebhook(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return DISCORD_WEBHOOK_REGEX.matches(trimmed)
    }
}
