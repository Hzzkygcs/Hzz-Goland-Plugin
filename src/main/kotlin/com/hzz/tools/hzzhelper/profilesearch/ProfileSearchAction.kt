package com.hzz.tools.hzzhelper.profilesearch

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.project.DumbAwareAction

/** Find in Files with search profiles. Separate from the platform action so that it has its own shortcut. */
class ProfileSearchAction : DumbAwareAction() {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR)
        // Like the platform dialog, start in the folder when invoked on one in the Project view.
        val folder = e.getData(CommonDataKeys.VIRTUAL_FILE)
            ?.takeIf { editor == null && it.isDirectory && it.path != project.basePath }
        ProfileSearchDialog.show(
            project,
            editor?.selectionModel?.selectedText,
            folder?.let { SearchArea.InDirectory(it, true) },
            e.getData(CommonDataKeys.VIRTUAL_FILE)
        )
    }
}
