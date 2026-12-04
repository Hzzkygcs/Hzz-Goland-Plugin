@file:Suppress("UnstableApiUsage")

package com.hzz.tools.hzzhelper.stickylines

import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.VisualPosition
import com.intellij.openapi.editor.colors.EditorFontType
import com.intellij.openapi.editor.impl.EditorImpl
import com.intellij.openapi.editor.markup.CustomHighlighterOrder
import com.intellij.openapi.editor.markup.CustomHighlighterRenderer
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.util.Key
import com.intellij.ui.ColorUtil
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import java.awt.Graphics
import java.awt.Rectangle

/**
 * The sticky panel prints the editor's own content line by line, so a highlighter over the whole document
 * is able to draw on top of pinned lines. Does nothing when the editor itself is painted.
 */
object StickyDecorationRenderer : CustomHighlighterRenderer {
    private val HIGHLIGHTER_KEY = Key.create<RangeHighlighter>("hzz.go.sticky.lines.highlighter")

    fun install(editor: EditorImpl) {
        if (editor.getUserData(HIGHLIGHTER_KEY)?.isValid == true) return
        val highlighter = editor.markupModel.addRangeHighlighter(
            null, 0, editor.document.textLength, HighlighterLayer.FIRST, HighlighterTargetArea.EXACT_RANGE
        )
        highlighter.isGreedyToLeft = true
        highlighter.isGreedyToRight = true
        highlighter.customRenderer = this
        editor.putUserData(HIGHLIGHTER_KEY, highlighter)
    }

    override fun getOrder(): CustomHighlighterOrder = CustomHighlighterOrder.AFTER_TEXT

    override fun paint(editor: Editor, highlighter: RangeHighlighter, g: Graphics) {
        if (editor !is EditorImpl || !editor.isStickyLinePainting) return
        val clip = g.clipBounds ?: return
        val visualLine = editor.yToVisualLine(clip.y + clip.height / 2)
        val logicalLine = editor.visualToLogicalPosition(VisualPosition(visualLine, 0)).line
        val decoration = GoStickyLinesModel.get(editor)?.decorations?.get(logicalLine) ?: return

        val g2 = g.create()
        try {
            val line = Rectangle(clip.x, editor.visualLineToY(visualLine), clip.width, editor.lineHeight)
            decoration.replacementText?.let { paintReplacement(editor, g2, line, logicalLine, it) }
            if (decoration.gapAbove) paintDoubleLine(g2, line, line.y)
            if (decoration.gapBelow) paintDoubleLine(g2, line, line.y + line.height - JBUI.scale(GAP_MARK_HEIGHT))
        } finally {
            g2.dispose()
        }
    }

    private fun paintReplacement(editor: EditorImpl, g: Graphics, line: Rectangle, logicalLine: Int, text: String) {
        g.color = ColorUtil.mix(editor.backgroundColor, JBColor.RED, 0.15)
        g.fillRect(line.x, line.y, line.width, line.height)

        val document = editor.document
        var textStart = document.getLineStartOffset(logicalLine)
        val lineEnd = document.getLineEndOffset(logicalLine)
        while (textStart < lineEnd && document.charsSequence[textStart].isWhitespace()) textStart++

        g.font = editor.colorsScheme.getFont(EditorFontType.PLAIN)
        g.color = editor.colorsScheme.defaultForeground
        g.drawString(text, editor.offsetToXY(textStart).x, line.y + editor.ascent)
    }

    private fun paintDoubleLine(g: Graphics, line: Rectangle, y: Int) {
        g.color = JBColor.GRAY
        val thickness = JBUI.scale(1)
        g.fillRect(line.x, y, line.width, thickness)
        g.fillRect(line.x, y + 2 * thickness, line.width, thickness)
    }

    private const val GAP_MARK_HEIGHT = 3
}
