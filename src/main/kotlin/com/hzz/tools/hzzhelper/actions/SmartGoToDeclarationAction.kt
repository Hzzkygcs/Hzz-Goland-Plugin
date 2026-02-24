package com.hzz.tools.hzzhelper.actions

import com.psi.GoMethodSpec
import com.hzz.tools.hzzhelper.settings.SmartGoToSettingsState
import com.intellij.codeInsight.navigation.NavigationUtil
import com.intellij.codeInsight.navigation.actions.GotoDeclarationAction
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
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
            NavigationUtil.getPsiElementPopup(targets, "Declarations or Usages").showInBestPositionFor(editor)
            return
        }

        // Exactly 1 target
        val target = targets[0]
        
        // Check if it's a method of an interface
        // In Go, interface methods are heavily represented by GoMethodSpec
        if (target is GoMethodSpec) {
             val regexStr = SmartGoToSettingsState.getInstance().implementationFilterRegex
             val regex = Regex(regexStr)

             // Search for implementations
             val query = DefinitionsScopedSearch.search(target)
             val implementations = query.findAll()
             
             // Filter
             val filtered = implementations.filter { impl ->
                 // filter by implementation name or text
                 val implName = impl.presentation?.presentableText ?: impl.text
                 val containingFile = impl.containingFile?.name ?: ""
                 regex.containsMatchIn(implName) || regex.containsMatchIn(containingFile)
             }.toTypedArray()
             
             if (filtered.isNotEmpty()) {
                 if (filtered.size == 1) {
                     NavigationUtil.activateFileWithPsiElement(filtered[0])
                 } else {
                     NavigationUtil.getPsiElementPopup(filtered, "Implementations matching regex").showInBestPositionFor(editor)
                 }
                 return
             }
        }
        
        // Fallback: just navigate to the declaration
        NavigationUtil.activateFileWithPsiElement(target)
    }
}
