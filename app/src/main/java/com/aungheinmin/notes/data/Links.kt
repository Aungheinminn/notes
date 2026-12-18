package com.aungheinmin.notes.data

private const val TLDS = "com|net|org|io|dev|app|co|me|edu|gov|info|ai|xyz|tv|us|uk|ca|de|jp|fr|au|in|ly|gg|to"

private val LINK = Regex(
    "(?i)(?<![\\w@.])(?:https?://[^\\s<>\"]+|www\\.[^\\s<>\"]+|[a-z0-9][a-z0-9-]*(?:\\.[a-z0-9-]+)*\\.(?:$TLDS)\\b(?:[/?#][^\\s<>\"]*)?)",
)

private const val TRAILING_PUNCTUATION = ".,;:!?'\""

/**
 * The web addresses in [text]: anything starting with http(s):// or www., and bare domains on common endings like
 * example.com/path. A sentence's closing punctuation, and a closing bracket with no opening one, stay out of it.
 */
fun findLinks(text: String): List<IntRange> = LINK.findAll(text).mapNotNull { match ->
    var end = match.range.last + 1
    val start = match.range.first
    while (end > start) {
        val c = text[end - 1]
        val unmatched = (c == ')' && text.substring(start, end).count { it == '(' } < text.substring(start, end).count { it == ')' }) ||
            (c == ']' && '[' !in text.substring(start, end))
        if (c in TRAILING_PUNCTUATION || unmatched) end-- else break
    }
    (start until end).takeIf { end - start > 0 }
}.toList()

/** The address to open for [link]: bare domains get https://. */
fun linkUrl(link: String): String =
    if (link.startsWith("http://", ignoreCase = true) || link.startsWith("https://", ignoreCase = true)) link else "https://$link"
