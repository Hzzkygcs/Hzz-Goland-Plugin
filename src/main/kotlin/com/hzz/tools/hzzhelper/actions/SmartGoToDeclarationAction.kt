package com.hzz.tools.hzzhelper.actions

import com.goide.psi.GoMethodSpec
import com.goide.psi.GoStringLiteral
import com.hzz.tools.hzzhelper.settings.SmartGoToSettingsState
import com.intellij.codeInsight.navigation.PsiTargetNavigator
import com.intellij.codeInsight.navigation.actions.GotoDeclarationAction
import com.intellij.navigation.NavigationItem
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.pom.Navigatable
import com.intellij.psi.PsiElement
import com.intellij.psi.search.searches.DefinitionsScopedSearch
import com.intellij.psi.util.PsiTreeUtil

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
        
        // String literals are searched project-wide, so leave them to the native action, which runs off the EDT
        val leaf = e.getData(CommonDataKeys.PSI_FILE)?.findElementAt(offset)
        val onStringLiteral = PsiTreeUtil.getParentOfType(leaf, GoStringLiteral::class.java, false) != null

        // Find "Go to Declaration" targets
        val targets = if (onStringLiteral) PsiElement.EMPTY_ARRAY
        else GotoDeclarationAction.findAllTargetElements(project, editor, offset)
        
        if (targets.size == 1) {
            // Exactly 1 target
            val target = targets[0]
            
            // Check if it's a method of an interface
            if (target is GoMethodSpec) {
                 val whitelistRegexStr = SmartGoToSettingsState.getInstance().implementationFilterRegex
                 val blacklistRegexStr = SmartGoToSettingsState.getInstance().implementationBlacklistRegex
                 
                 val whitelistRegex = Regex(whitelistRegexStr)
                 val blacklistRegex = if (blacklistRegexStr.isNotBlank()) Regex(blacklistRegexStr) else null

                 // Search for implementations
                 val query = DefinitionsScopedSearch.search(target)
                 val implementations = query.findAll()
                 
                 // Filter
                 val filtered = implementations.filter { impl ->
                     val navItem = impl as? NavigationItem
                     val implName = navItem?.presentation?.presentableText ?: impl.text
                     val containingFile = impl.containingFile?.name ?: ""
                     val filePath = impl.containingFile?.virtualFile?.path ?: ""
                     
                     val matchesWhitelist = whitelistRegex.containsMatchIn(implName) || whitelistRegex.containsMatchIn(containingFile)
                     
                     val matchesBlacklist = blacklistRegex != null && (
                         blacklistRegex.containsMatchIn(implName) || 
                         blacklistRegex.containsMatchIn(containingFile) ||
                         blacklistRegex.containsMatchIn(filePath)
                     )
                     
                     matchesWhitelist && !matchesBlacklist
                 }
                 
                 if (filtered.isNotEmpty()) {
                     if (filtered.size == 1) {
                         navigate(filtered[0])
                     } else {
                         showPopup(filtered, "Implementations matching regex", editor)
                     }
                     return
                 }
            }
        }
        
        // Fallback: Delegate entirely to the native "Go to Declaration or Usages" Action
        val actionManager = com.intellij.openapi.actionSystem.ActionManager.getInstance()
        val defaultAction = actionManager.getAction(com.intellij.openapi.actionSystem.IdeActions.ACTION_GOTO_DECLARATION)
        defaultAction?.actionPerformed(e)
    }

    private fun navigate(element: PsiElement) {
        (element as? Navigatable)?.navigate(true)
    }

    private fun showPopup(elements: Collection<PsiElement>, title: String, editor: com.intellij.openapi.editor.Editor) {
        PsiTargetNavigator(elements.toList()).navigate(editor, title)
    }
}
