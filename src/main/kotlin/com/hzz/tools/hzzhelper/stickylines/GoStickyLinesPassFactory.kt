package com.hzz.tools.hzzhelper.stickylines

import com.goide.psi.GoFile
import com.intellij.codeHighlighting.TextEditorHighlightingPass
import com.intellij.codeHighlighting.TextEditorHighlightingPassFactory
import com.intellij.codeHighlighting.TextEditorHighlightingPassFactoryRegistrar
import com.intellij.codeHighlighting.TextEditorHighlightingPassRegistrar
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.impl.EditorImpl
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile

/** Collects Go control blocks in background each time the document changes. */
class GoStickyLinesPassFactory : TextEditorHighlightingPassFactoryRegistrar, TextEditorHighlightingPassFactory, DumbAware {

    override fun registerHighlightingPassFactory(registrar: TextEditorHighlightingPassRegistrar, project: Project) {
        registrar.registerTextEditorHighlightingPass(this, null, null, false, -1)
    }

    override fun createHighlightingPass(psiFile: PsiFile, editor: Editor): TextEditorHighlightingPass? {
        if (psiFile !is GoFile || editor !is EditorImpl || !editor.settings.areStickyLinesShown()) return null
        if (GoStickyLinesModel.get(editor)?.collectedStamp == editor.document.modificationStamp) return null
        return GoStickyLinesPass(psiFile, editor)
    }
}

private class GoStickyLinesPass(
    private val file: GoFile,
    private val editor: EditorImpl,
) : TextEditorHighlightingPass(file.project, editor.document), DumbAware {

    private var blocks: List<GoStickyBlock> = emptyList()

    override fun doCollectInformation(progress: ProgressIndicator) {
        blocks = GoStickyBlockCollector(editor.document).collect(file)
    }

    override fun doApplyInformationToEditor() {
        if (editor.isDisposed) return
        val model = GoStickyLinesModel.install(editor) ?: return
        StickyDecorationRenderer.install(editor)
        model.update(blocks, editor.document.modificationStamp)
    }
}
