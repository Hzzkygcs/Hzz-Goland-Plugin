package com.hzz.tools.hzzhelper.profilesearch

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.IdeGlassPane
import com.intellij.ui.PopupBorder
import com.intellij.ui.WindowMoveListener
import com.intellij.ui.WindowResizeListenerEx
import com.intellij.util.ui.UIUtil
import java.awt.Dialog
import javax.swing.JComponent
import javax.swing.JRootPane
import javax.swing.border.Border

/** Undecorated window which closes when it loses focus unless pinned, like the platform's Find in Files. */
class ProfileSearchDialog private constructor(private val project: Project, contextFile: VirtualFile?) :
    DialogWrapper(project, null, true, IdeModalityType.MODELESS, false) {

    private val panel = ProfileSearchPanel(project, disposable, contextFile) { close(CANCEL_EXIT_CODE) }

    init {
        title = "Find in Files with Profile"
        init()
        rootPane.defaultButton = null
        setUndecorated(true)
        rootPane.windowDecorationStyle = JRootPane.NONE
        rootPane.border = PopupBorder.Factory.create(true, true)
        (window as? Dialog)?.let { UIUtil.markAsPossibleOwner(it) } // for popups opened from this window
        WindowMoveListener(panel).installTo(panel.header)
        (rootPane.glassPane as? IdeGlassPane)?.let { WindowResizeListenerEx(it, rootPane, true).install(disposable) }
    }

    override fun createCenterPanel(): JComponent = panel

    override fun createContentPaneBorder(): Border? = null

    override fun getPreferredFocusedComponent(): JComponent = panel.searchField

    override fun getDimensionServiceKey(): String = "hzz.helper.profile.search"

    override fun dispose() {
        if (project.getUserData(KEY) === this) project.putUserData(KEY, null)
        super.dispose()
    }

    companion object {
        private val KEY = Key.create<ProfileSearchDialog>("hzz.helper.profile.search.dialog")

        fun show(project: Project, query: String?, area: SearchArea?, contextFile: VirtualFile? = null) {
            val open = project.getUserData(KEY)?.takeIf { !it.isDisposed && it.isVisible }
            val dialog = open ?: ProfileSearchDialog(project, contextFile).also { project.putUserData(KEY, it) }
            dialog.panel.start(query, area)
            if (open == null) {
                dialog.show()
                // Only now, otherwise the focus changes while opening could close it.
                dialog.setOnDeactivationAction { if (dialog.panel.canCloseOnDeactivation()) dialog.close(CANCEL_EXIT_CODE) }
            } else {
                dialog.toFront()
                dialog.panel.searchField.requestFocusInWindow()
            }
        }
    }
}
