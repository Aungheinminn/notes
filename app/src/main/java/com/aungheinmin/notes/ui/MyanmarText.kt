package com.aungheinmin.notes.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.aungheinmin.notes.ui.theme.NotoSansMyanmar

private fun isMyanmar(c: Char) = c in 'က'..'႟' || c in 'ꧠ'..'꧿' || c in 'ꩠ'..'ꩿ'

private val MyanmarSpan = SpanStyle(fontFamily = NotoSansMyanmar)

/**
 * Sets the bundled Myanmar font on just the Myanmar runs of [text], which starts at [offset] in the string being
 * built. Making it the font for all text would hand Latin text its much taller line metrics and push it off centre.
 */
fun AnnotatedString.Builder.addMyanmarFont(text: CharSequence, offset: Int = 0) {
    var i = 0
    while (i < text.length) {
        if (!isMyanmar(text[i])) {
            i++
            continue
        }
        val start = i
        while (i < text.length && isMyanmar(text[i])) i++
        addStyle(MyanmarSpan, offset + start, offset + i)
    }
}

fun AnnotatedString.withMyanmarFont(): AnnotatedString =
    if (text.none(::isMyanmar)) this else buildAnnotatedString {
        append(this@withMyanmarFont)
        addMyanmarFont(text)
    }

fun myanmarText(text: String): AnnotatedString = AnnotatedString(text).withMyanmarFont()

/** For text fields showing what the user typed, such as folder names and table cells. */
object MyanmarFontTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(text.withMyanmarFont(), OffsetMapping.Identity)
}
