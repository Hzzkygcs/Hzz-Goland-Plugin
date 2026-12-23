package com.hzz.tools.hzzhelper.actions

import com.intellij.codeInsight.hint.HintManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.ide.CopyPasteManager
import java.awt.datatransfer.StringSelection

/**
 * Copies "<absolute path>:<line>" for the caret, or "<absolute path>:<start>-<end>"
 * when the selection spans more than one line. Line numbers are 1-based.
 */
class CopyAbsolutePathWithLineAction : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible =
            e.getData(CommonDataKeys.EDITOR) != null && e.getData(CommonDataKeys.VIRTUAL_FILE) != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return

        val text = "${file.path}:${lineSpec(editor)}"
        CopyPasteManager.getInstance().setContents(StringSelection(text))
        HintManager.getInstance().showInformationHint(editor, "Copied: $text")
    }

    companion object {
        fun lineSpec(editor: Editor): String {
            val document = editor.document
            val selection = editor.selectionModel
            if (!selection.hasSelection()) {
                return (editor.caretModel.logicalPosition.line + 1).toString()
            }
            val start = selection.selectionStart
            var end = selection.selectionEnd
            val startLine = document.getLineNumber(start)
            var endLine = document.getLineNumber(end)
            // A selection ending at column 0 of the next line (e.g. full-line selection) shouldn't include that line
            if (endLine > startLine && end == document.getLineStartOffset(endLine)) {
                endLine--
            }
            return if (endLine > startLine) "${startLine + 1}-${endLine + 1}" else "${startLine + 1}"
        }
    }
}
