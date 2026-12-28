package com.aungheinmin.notes.data

/**
 * The body of a note made from what another app shared, or null when there was no text. Browsers put the page's title
 * in [subject] and its address in [text], so the title becomes the first line unless the text starts with it already.
 */
fun sharedNoteBody(subject: String?, text: String?): String? {
    val title = subject.orEmpty().tidied().replace('\n', ' ')
    val body = text.orEmpty().tidied()
    return when {
        body.isEmpty() -> title.ifEmpty { null }
        title.isEmpty() || body.lineSequence().first().contains(title, ignoreCase = true) -> body
        else -> "$title\n$body"
    }
}

private fun String.tidied() = replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "").trim()
