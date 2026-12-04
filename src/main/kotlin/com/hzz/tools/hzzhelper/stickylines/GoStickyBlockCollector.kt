package com.hzz.tools.hzzhelper.stickylines

import com.goide.psi.GoBlock
import com.goide.psi.GoCaseClause
import com.goide.psi.GoElseStatement
import com.goide.psi.GoForStatement
import com.goide.psi.GoFunctionOrMethodDeclaration
import com.goide.psi.GoIfStatement
import com.intellij.openapi.editor.Document
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiRecursiveElementWalkingVisitor
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.endOffset
import com.intellij.psi.util.startOffset

/**
 * @property range from the header to the place where the header stops being relevant
 * @property replacementText shown on the sticky panel instead of the header's own text
 */
data class GoStickyBlock(
    val range: TextRange,
    val priority: StickyPriority,
    val replacementText: String? = null,
)

/** Constructs shorter than this never become sticky, same as the platform's own threshold. */
const val MIN_STICKY_ROWS = 5

class GoStickyBlockCollector(private val document: Document) {
    private val blocks = mutableListOf<GoStickyBlock>()

    fun collect(file: PsiFile): List<GoStickyBlock> {
        file.accept(object : PsiRecursiveElementWalkingVisitor() {
            override fun visitElement(element: PsiElement) {
                ProgressManager.checkCanceled()
                collectFrom(element)
                super.visitElement(element)
            }
        })
        return blocks
    }

    private fun collectFrom(element: PsiElement) {
        when (element) {
            is GoFunctionOrMethodDeclaration -> {
                val start = element.func?.startOffset ?: element.startOffset
                if (isLongEnough(start, element.endOffset)) add(start, element.endOffset, StickyPriority.SUPER_HIGH)
            }
            is GoForStatement -> {
                if (isLongEnough(element)) add(element.startOffset, element.endOffset, StickyPriority.HIGH)
            }
            is GoIfStatement -> {
                // "else if" is collected together with the first "if" of the chain
                if (element.parent !is GoElseStatement && isLongEnough(element)) addIfChain(element)
            }
            else -> {
                val clauses = PsiTreeUtil.getChildrenOfTypeAsList(element, GoCaseClause::class.java)
                if (clauses.isNotEmpty() && isLongEnough(element)) addSwitch(element, clauses)
            }
        }
    }

    private fun addIfChain(root: GoIfStatement) {
        add(root.startOffset, bodyEnd(root), StickyPriority.HIGH)

        // The first "if" stays, less important, through "else if" branches but not "else", which shows its condition.
        var elseIfsEnd = root.endOffset
        val conditions = mutableListOf(conditionText(root))
        var elseBranch = root.elseStatement
        while (elseBranch != null) {
            val start = elseBranch.startOffset
            val elseIf = elseBranch.ifStatement
            if (elseIf == null) {
                val negated = conditions.joinToString(" && ") { "NOT ($it)" }
                add(start, elseBranch.endOffset, StickyPriority.HIGH, negated)
                elseIfsEnd = start
            } else {
                add(start, bodyEnd(elseIf), StickyPriority.HIGH)
                conditions += conditionText(elseIf)
            }
            elseBranch = elseIf?.elseStatement
        }
        add(root.startOffset, elseIfsEnd, StickyPriority.MEDIUM)
    }

    private fun addSwitch(switch: PsiElement, clauses: List<GoCaseClause>) {
        add(switch.startOffset, switch.endOffset, StickyPriority.MEDIUM)
        clauses.forEachIndexed { i, clause ->
            val end = clauses.getOrNull(i + 1)?.startOffset ?: switch.endOffset
            add(clause.startOffset, end, StickyPriority.HIGH)
        }
    }

    private fun bodyEnd(statement: GoIfStatement): Int =
        PsiTreeUtil.getChildOfType(statement, GoBlock::class.java)?.endOffset ?: statement.endOffset

    /** Everything between "if" and "{", on a single line. */
    private fun conditionText(statement: GoIfStatement): String {
        val start = statement.`if`.endOffset
        val end = PsiTreeUtil.getChildOfType(statement, GoBlock::class.java)?.startOffset ?: statement.endOffset
        return document.charsSequence.subSequence(start, end).trim().replace(WHITESPACE, " ")
    }

    private fun add(start: Int, end: Int, priority: StickyPriority, replacementText: String? = null) {
        blocks += GoStickyBlock(TextRange(start, end), priority, replacementText)
    }

    private fun isLongEnough(element: PsiElement) = isLongEnough(element.startOffset, element.endOffset)

    private fun isLongEnough(start: Int, end: Int) =
        document.getLineNumber(end) - document.getLineNumber(start) + 1 >= MIN_STICKY_ROWS

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}
