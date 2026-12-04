package com.hzz.tools.hzzhelper.stringnav

import com.goide.psi.GoStringLiteral
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiElement
import com.intellij.psi.impl.FakePsiElement

/**
 * Single "declaration" of a string literal. Searching only on navigation keeps Cmd+hover cheap and lets us show
 * our own popup, because the platform's "Choose Declaration" popup cannot be extended.
 */
class StringOccurrencesTarget(private val literal: GoStringLiteral, private val editor: Editor) : FakePsiElement() {
    override fun getParent(): PsiElement = literal

    override fun getName(): String = literal.text

    override fun getTextOffset(): Int = literal.textOffset

    override fun canNavigate(): Boolean = true

    override fun canNavigateToSource(): Boolean = true

    override fun navigate(requestFocus: Boolean) {
        val options = StringLiteralNavSettingsState.getInstance().matchOptions
        val occurrences = ActionUtil.underModalProgress(project, "Searching String Literals...") {
            StringOccurrenceSearch.find(literal, options)
        }
        val single = occurrences.singleOrNull()
        if (single != null) single.navigate(project)
        else StringOccurrencesPopup(literal, options, occurrences).show(editor)
    }
}
