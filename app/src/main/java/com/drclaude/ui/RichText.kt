package com.drclaude.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

private val MARKS = Regex("""\*\*(.+?)\*\*|`([^`\n]+)`""")
private val HEADING = Regex("""^#{1,6}\s+(.*)$""")
private val BULLET = Regex("""^(\s*)[-*•]\s+(.*)$""")

/** The little formatting a model writes, shown as formatting: **bold**, `code`, headings and lists. */
fun richText(text: String): AnnotatedString = buildAnnotatedString {
    text.lines().filterNot { it.trim().startsWith("```") }.forEachIndexed { i, line ->
        if (i > 0) append('\n')
        val heading = HEADING.find(line)
        val bullet = BULLET.find(line)
        val start = length
        marks(when {
            heading != null -> heading.groupValues[1]
            bullet != null -> "${bullet.groupValues[1]}•  ${bullet.groupValues[2]}"
            else -> line
        })
        if (heading != null) addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
    }
}

private fun AnnotatedString.Builder.marks(line: String) {
    var at = 0
    for (m in MARKS.findAll(line)) {
        append(line, at, m.range.first)
        val bold = m.groupValues[1]
        val start = length
        append(bold.ifEmpty { m.groupValues[2] })
        addStyle(if (bold.isNotEmpty()) SpanStyle(fontWeight = FontWeight.Bold) else SpanStyle(fontFamily = FontFamily.Monospace), start, length)
        at = m.range.last + 1
    }
    append(line, at, line.length)
}
