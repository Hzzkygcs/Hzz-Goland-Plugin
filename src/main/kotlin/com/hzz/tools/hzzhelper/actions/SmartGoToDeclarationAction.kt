package com.hzz.tools.hzzhelper.actions

import com.goide.psi.GoMethodSpec
import com.hzz.tools.hzzhelper.settings.SmartGoToSettingsState
import com.intellij.codeInsight.navigation.actions.GotoDeclarationAction
import com.intellij.ide.util.DefaultPsiElementCellRenderer
import com.intellij.navigation.NavigationItem
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.pom.Navigatable
import com.intellij.psi.PsiElement
import com.intellij.psi.search.searches.DefinitionsScopedSearch

class SmartGoToDeclarationAction : AnAction() {

    override fun update(e: AnActionEvent) {
        val project = e.project
        val editor = e.getData(CommonDataKeys.EDITOR)
        e.presentation.isEnabledAndVisible = project != null && editor != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        
        val offset = editor.caretModel.offset
        
        // Find "Go to Declaration" targets
        val targets = GotoDeclarationAction.findAllTargetElements(project, editor, offset)
        
        if (targets.isEmpty()) {
            return
        }

        if (targets.size > 1) {
            // Display popup if > 1
            showPopup(targets, "Declarations or Usages", editor)
            return
        }

        // Exactly 1 target
        val target = targets[0]
        
        // Check if it's a method of an interface
        if (target is GoMethodSpec) {
             val regexStr = SmartGoToSettingsState.getInstance().implementationFilterRegex
             val regex = Regex(regexStr)

             // Search for implementations
             val query = DefinitionsScopedSearch.search(target)
             val implementations = query.findAll()
             
             // Filter
             val filtered = implementations.filter { impl ->
                 val navItem = impl as? NavigationItem
                 val implName = navItem?.presentation?.presentableText ?: impl.text
                 val containingFile = impl.containingFile?.name ?: ""
                 regex.containsMatchIn(implName) || regex.containsMatchIn(containingFile)
             }.toTypedArray()
             
             if (filtered.isNotEmpty()) {
                 if (filtered.size == 1) {
                     navigate(filtered[0])
                 } else {
                     showPopup(filtered, "Implementations matching regex", editor)
                 }
                 return
             }
        }
        
        // Fallback: just navigate to the declaration
        navigate(target)
    }

    private fun navigate(element: PsiElement) {
        (element as? Navigatable)?.navigate(true)
    }

    private fun showPopup(elements: Array<PsiElement>, title: String, editor: com.intellij.openapi.editor.Editor) {
        JBPopupFactory.getInstance()
            .createPopupChooserBuilder(elements.toList())
            .setRenderer(DefaultPsiElementCellRenderer())
            .setTitle(title)
            .setItemChosenCallback { selected -> navigate(selected) }
            .createPopup()
            .showInBestPositionFor(editor)
    }
}
