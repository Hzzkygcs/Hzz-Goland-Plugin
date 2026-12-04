@file:Suppress("UnstableApiUsage")

package com.hzz.tools.hzzhelper.stickylines

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.editor.RangeMarker
import com.intellij.openapi.editor.impl.EditorImpl
import com.intellij.openapi.editor.impl.stickyLines.StickyLine
import com.intellij.openapi.editor.impl.stickyLines.StickyLinesModel
import com.intellij.openapi.editor.impl.stickyLines.VisualStickyLines
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.TextRange
import com.intellij.util.Processor
import kotlin.math.ceil

/** Extra painting for a pinned line. */
data class StickyDecoration(val replacementText: String?, val gapAbove: Boolean, val gapBelow: Boolean)

/**
 * Feeds the platform's sticky panel of one editor with control blocks in addition to the [platformModel] lines,
 * and decides which lines stay when they don't all fit.
 *
 * The platform has no extension point for this, so [install] replaces the model inside the editor's panel.
 */
class GoStickyLinesModel private constructor(
    private val editor: EditorImpl,
    private val platformModel: StickyLinesModel,
) : StickyLinesModel by platformModel {

    private class TrackedBlock(val marker: RangeMarker, val block: GoStickyBlock)

    private class Candidate(val line: StickyLine, val scope: StickyScope, val replacementText: String?)

    private var blocks: List<TrackedBlock> = emptyList()

    /** Keyed by the logical line of the header. */
    var decorations: Map<Int, StickyDecoration> = emptyMap()
        private set

    /** Document stamp [blocks] were collected for. */
    var collectedStamp: Long = -1
        private set

    fun update(newBlocks: List<GoStickyBlock>, stamp: Long) {
        blocks.forEach { it.marker.dispose() }
        blocks = newBlocks.map { TrackedBlock(editor.document.createRangeMarker(it.range), it) }
        collectedStamp = stamp
        platformModel.notifyLinesUpdate()
    }

    /** Called by the panel each time the topmost visible line changes. */
    override fun processStickyLines(startOffset: Int, endOffset: Int, processor: Processor<in StickyLine>) {
        val candidates = collectCandidates(startOffset, endOffset)
        val selection = selectStickyRows(candidates.map { it.scope }, panelCapacity())

        val newDecorations = HashMap<Int, StickyDecoration>()
        val pinned = mutableListOf<StickyLine>()
        for ((row, sameRow) in candidates.groupBy { it.scope.headerRow }) {
            if (selection != null && row !in selection.keptHeaders) continue
            val widest = sameRow.maxBy { it.scope.endRow }
            pinned += widest.line
            newDecorations[widest.line.primaryLine()] = StickyDecoration(
                replacementText = widest.replacementText,
                gapAbove = selection != null && row in selection.gapAbove,
                gapBelow = selection?.gapBelow == row,
            )
        }
        decorations = newDecorations
        for (line in pinned) {
            if (!processor.process(line)) return
        }
    }

    private fun collectCandidates(startOffset: Int, endOffset: Int): List<Candidate> {
        val topY = editor.visualLineToY(editor.yToVisualLine(editor.scrollingModel.visibleArea.y))
        val lineHeight = editor.lineHeight.toDouble()
        fun visualLine(logicalLine: Int) = editor.logicalToVisualPosition(LogicalPosition(logicalLine, 0)).line
        fun row(visualLine: Int) = ceil((editor.visualLineToY(visualLine) - topY) / lineHeight).toInt()

        val result = mutableListOf<Candidate>()
        fun add(line: StickyLine, priority: StickyPriority, minRows: Int, replacementText: String?) {
            val header = visualLine(line.primaryLine())
            val end = visualLine(line.scopeLine())
            if (end - header + 1 < minRows) return // too short, or folded
            result += Candidate(line, StickyScope(row(header), row(end), priority), replacementText)
        }

        for (tracked in blocks) {
            val marker = tracked.marker
            if (!marker.isValid || marker.startOffset > endOffset || marker.endOffset < startOffset) continue
            add(BlockStickyLine(marker), tracked.block.priority, MIN_BRANCH_ROWS, tracked.block.replacementText)
        }
        platformModel.processStickyLines(startOffset, endOffset) { line ->
            add(line, StickyPriority.HIGH, MIN_STICKY_ROWS, null)
            true
        }
        return result
    }

    /** The configured limit, or less in a small editor. Mirrors `VisualStickyLines.isPanelTooBig`. */
    private fun panelCapacity(): Int {
        val fitting = editor.scrollingModel.visibleArea.height / 2 / editor.lineHeight - 1
        return minOf(editor.settings.stickyLinesLimit, fitting)
    }

    private inner class BlockStickyLine(private val marker: RangeMarker) : StickyLine {
        override fun primaryLine(): Int = editor.document.getLineNumber(marker.startOffset)
        override fun scopeLine(): Int = editor.document.getLineNumber(marker.endOffset)
        override fun navigateOffset(): Int = marker.startOffset
        override fun textRange(): TextRange = marker.textRange
        override fun debugText(): String? = null
        override fun compareTo(other: StickyLine): Int =
            compareValuesBy(this, other, { it.primaryLine() }, { -it.scopeLine() })
    }

    companion object {
        private val LOG = logger<GoStickyLinesModel>()
        private val KEY = Key.create<GoStickyLinesModel>("hzz.go.sticky.lines.model")

        /** A branch of a long construct is pinned even if the branch itself is short. */
        private const val MIN_BRANCH_ROWS = 2

        fun get(editor: EditorImpl): GoStickyLinesModel? = editor.getUserData(KEY)

        /** Returns null, leaving the stock sticky lines untouched, if this IDE version is not supported. */
        fun install(editor: EditorImpl): GoStickyLinesModel? {
            get(editor)?.let { return it }
            val project = editor.project ?: return null
            try {
                val manager = field(EditorImpl::class.java, "myStickyLinesManager").get(editor) ?: return null
                val visualLines = field(manager.javaClass, "visualStickyLines").get(manager)
                val modelField = field(VisualStickyLines::class.java, "stickyModel")
                val minSizeField = field(VisualStickyLines::class.java, "scopeMinSize")

                val platformModel = StickyLinesModel.getModel(project, editor.document) ?: return null
                val model = GoStickyLinesModel(editor, platformModel)
                minSizeField.setInt(visualLines, MIN_BRANCH_ROWS) // the model checks the size on its own
                modelField.set(visualLines, model)
                editor.putUserData(KEY, model)
                return model
            } catch (e: ReflectiveOperationException) {
                LOG.warn("Control blocks in sticky lines are not supported by this IDE version", e)
            } catch (e: LinkageError) {
                LOG.warn("Control blocks in sticky lines are not supported by this IDE version", e)
            }
            return null
        }

        private fun field(owner: Class<*>, name: String) =
            owner.getDeclaredField(name).apply { isAccessible = true }
    }
}
