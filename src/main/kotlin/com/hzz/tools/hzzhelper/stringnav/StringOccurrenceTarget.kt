package com.hzz.tools.hzzhelper.stringnav

import com.goide.psi.GoStringLiteral
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.psi.PsiElement
import com.intellij.psi.impl.FakePsiElement
import javax.swing.Icon

/** Wraps a literal so the target popup shows its source line and file:line instead of only the literal text. */
class StringOccurrenceTarget(private val literal: GoStringLiteral) : FakePsiElement() {
    override fun getParent(): PsiElement = literal

    override fun getTextOffset(): Int = literal.textOffset

    override fun getName(): String = literal.text

    override fun getPresentableText(): String {
        val text = literal.containingFile.viewProvider.contents
        val start = text.lastIndexOf('\n', literal.textOffset - 1) + 1
        val end = text.indexOf('\n', literal.textOffset).let { if (it < 0) text.length else it }
        return text.substring(start, end).trim().take(MAX_LINE_LENGTH)
    }

    override fun getLocationString(): String {
        val file = literal.containingFile
        val line = file.viewProvider.contents.subSequence(0, literal.textOffset).count { it == '\n' } + 1
        return "${projectRelativePath(project, file.virtualFile).removePrefix("/")}:$line"
    }

    override fun getIcon(open: Boolean): Icon? = literal.containingFile.getIcon(0)

    override fun canNavigate(): Boolean = true

    override fun canNavigateToSource(): Boolean = true

    override fun navigate(requestFocus: Boolean) {
        OpenFileDescriptor(project, literal.containingFile.virtualFile, literal.textOffset).navigate(requestFocus)
    }

    // The platform may recompute targets, so identity must follow the wrapped literal.
    override fun equals(other: Any?): Boolean = other is StringOccurrenceTarget && other.literal == literal

    override fun hashCode(): Int = literal.hashCode()

    private companion object {
        const val MAX_LINE_LENGTH = 120
    }
}
