package com.mbox.app.utils

import com.mbox.app.models.PlaylistItem
import com.mbox.app.security.InputValidator
import java.util.UUID

object M3uParser {

    data class ParseResult(
        val items: List<PlaylistItem>,
        val skippedCount: Int
    )

    fun parse(content: String): ParseResult {
        val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val items = mutableListOf<PlaylistItem>()
        var skipped = 0

        var pendingTitle = ""
        var pendingLogo = ""
        var pendingGroup = "General"
        var pendingUserAgent = ""
        var pendingReferer = ""
        var order = 0

        for (line in lines) {
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> continue
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    pendingLogo = extractAttr(line, "tvg-logo")
                    pendingGroup = extractAttr(line, "group-title").ifBlank { "General" }
                    val commaIdx = line.lastIndexOf(',')
                    pendingTitle = if (commaIdx >= 0 && commaIdx + 1 < line.length) {
                        line.substring(commaIdx + 1).trim()
                    } else {
                        "Stream ${order + 1}"
                    }
                }
                line.startsWith("#EXTVLCOPT:http-user-agent=", ignoreCase = true) -> {
                    pendingUserAgent = line.substringAfter('=').trim()
                }
                line.startsWith("#EXTVLCOPT:http-referrer=", ignoreCase = true) ||
                    line.startsWith("#EXTVLCOPT:http-referer=", ignoreCase = true) -> {
                    pendingReferer = line.substringAfter('=').trim()
                }
                line.startsWith("#") -> continue
                else -> {
                    if (InputValidator.isSafeStreamUrl(line)) {
                        val lower = line.lowercase()
                        val inferredType = if (
                            lower.endsWith(".mp4") || lower.endsWith(".mkv") ||
                            lower.endsWith(".webm") || lower.endsWith(".mov")
                        ) "movie" else "live"

                        items += PlaylistItem(
                            id = UUID.randomUUID().toString().take(12),
                            title = pendingTitle.ifBlank { "Channel ${order + 1}" },
                            streamUrl = line,
                            logoUrl = pendingLogo,
                            group = pendingGroup,
                            type = inferredType,
                            userAgent = pendingUserAgent,
                            referer = pendingReferer,
                            order = order++
                        )
                    } else {
                        skipped++
                    }
                    pendingTitle = ""
                    pendingLogo = ""
                    pendingGroup = "General"
                    pendingUserAgent = ""
                    pendingReferer = ""
                }
            }
        }
        return ParseResult(items, skipped)
    }

    private fun extractAttr(extInfLine: String, attrName: String): String {
        val regex = Regex("""$attrName\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        return regex.find(extInfLine)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }
}
