package shina.wallwarRebirth.copy

import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.contents.PlainTextContents
import java.text.BreakIterator
import java.util.Locale
import java.util.Optional

object DescriptionWrap {
    // Approximate the default font on the server: a CJK character takes two columns.
    private const val LINE_COLUMNS = 52

    private data class Run(val start: Int, val end: Int, val style: Style)

    fun lines(component: Component): List<Component> {
        if (!isLiteral(component)) return listOf(component)
        val text = component.string
        if ('\n' !in text && columns(text) <= LINE_COLUMNS) return listOf(component)

        val runs = ArrayList<Run>()
        var offset = 0
        component.visit<Unit>({ style, part ->
            runs.add(Run(offset, offset + part.length, style))
            offset += part.length
            Optional.empty()
        }, Style.EMPTY)

        val breaks = BreakIterator.getLineInstance(Locale.SIMPLIFIED_CHINESE)
        return buildList {
            var paragraphStart = 0
            for (paragraph in text.split('\n')) {
                breaks.setText(paragraph)
                var start = 0
                if (paragraph.isBlank()) {
                    add(Component.empty())
                    paragraphStart += paragraph.length + 1
                    continue
                }
                while (start < paragraph.length) {
                    val end = breakAt(paragraph, start, breaks)
                    val from = paragraphStart + start
                    val to = from + paragraph.substring(start, end).trimEnd().length
                    val line = Component.empty().setStyle(component.style)
                    for (run in runs) {
                        val first = maxOf(from, run.start)
                        val last = minOf(to, run.end)
                        if (first < last) line.append(Component.literal(text.substring(first, last)).setStyle(run.style))
                    }
                    add(line)
                    start = end
                    while (start < paragraph.length && paragraph[start].isWhitespace()) start++
                }
                paragraphStart += paragraph.length + 1
            }
        }
    }

    private fun isLiteral(component: Component): Boolean =
        component.contents is PlainTextContents && component.siblings.all(::isLiteral)

    private fun breakAt(text: String, start: Int, breaks: BreakIterator): Int {
        var end = start
        var width = 0
        while (end < text.length) {
            val codePoint = text.codePointAt(end)
            width += columns(codePoint)
            if (width > LINE_COLUMNS) break
            end += Character.charCount(codePoint)
        }
        if (end == text.length || breaks.isBoundary(end)) return end
        val boundary = breaks.preceding(end)
        return if (boundary > start) boundary else end
    }

    private fun columns(text: String): Int = text.codePoints().map(::columns).sum()

    private fun columns(codePoint: Int): Int = if (codePoint >= 0x2e80) 2 else 1
}
