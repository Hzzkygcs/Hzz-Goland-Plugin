package com.hzz.tools.hzzhelper.profilesearch

import com.intellij.application.options.ModulesComboBox
import com.intellij.find.FindInProjectSettings
import com.intellij.find.FindModel
import com.intellij.find.SearchTextArea
import com.intellij.find.impl.FindInProjectUtil
import com.intellij.icons.AllIcons
import com.intellij.ide.util.scopeChooser.ScopeChooserCombo
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonShortcuts
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.keymap.KeymapUtil
import com.intellij.openapi.module.ModuleUtilCore
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.util.ProgressIndicatorBase
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.DumbAwareToggleAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.util.SystemInfo
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.ui.BadgeIconSupplier
import com.intellij.ui.CollectionListModel
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.ScrollingUtil
import com.intellij.ui.SideBorder
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.panels.HorizontalLayout
import com.intellij.usages.UsageViewPresentation
import com.intellij.usages.impl.UsagePreviewPanel
import com.intellij.util.Alarm
import com.intellij.util.ui.JBFont
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Component
import java.awt.KeyboardFocusManager
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.util.regex.PatternSyntaxException
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel
import javax.swing.ScrollPaneConstants
import javax.swing.event.DocumentEvent

/** Content of [ProfileSearchDialog], laid out like the platform's Find in Files. */
internal class ProfileSearchPanel(
    private val project: Project,
    private val parentDisposable: Disposable,
    contextFile: VirtualFile?,
    private val close: () -> Unit
) : JPanel(BorderLayout()) {
    private enum class AreaKind(val label: String) {
        PROJECT("In _Project"), MODULE("_Module"), DIRECTORY("_Directory"), SCOPE("_Scope")
    }

    private val settings = ProfileSearchSettingsState.getInstance()
    private val history = FindInProjectSettings.getInstance(project)
    private val searchAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, parentDisposable)
    private val previewAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, parentDisposable)
    private var running: ProgressIndicator? = null
    private var searchContext = FindModel.SearchContext.ANY
    private var areaKind = AreaKind.PROJECT
    private var updating = false

    /** True while a dialog opened from here is showing, which must not close this one. */
    private var childDialogOpen = false

    val searchField = JBTextArea(1, 25)
    private val searchArea = SearchTextArea(searchField, true)
    private val infoLabel = JBLabel().apply { foreground = UIUtil.getContextHelpForeground() }
    private val profileCombo = ComboBox<String>()

    private val moduleCombo = ModulesComboBox()
    private val directoryField = TextFieldWithBrowseButton()
    private val recursiveCheckbox = JBCheckBox("Recursive", true)
    private val scopeCombo = ScopeChooserCombo()
    private val areaCards = JPanel(CardLayout())
    private val areaToolbar: ActionToolbar

    private val rows = CollectionListModel<ProfileSearchRow>()
    val results = object : JBList<ProfileSearchRow>(rows) {
        // Long lines are cut so that the file name on the right stays visible.
        override fun getScrollableTracksViewportWidth() = true
    }
    private val previewTitle = SimpleColoredComponent()
    private val preview = UsagePreviewPanel(project, UsageViewPresentation(), true)
    private val previewContainer = JPanel(BorderLayout())
    private val openButton = JButton("Open in Find Window")
    val header: JComponent

    init {
        Disposer.register(parentDisposable, preview)
        Disposer.register(parentDisposable, scopeCombo)
        Disposer.register(parentDisposable) { running?.cancel() }

        setupSearchField()
        header = buildHeader()
        areaToolbar = buildAreaToolbar()
        setupAreaControls(contextFile)
        setupResults()

        val top = JPanel(BorderLayout())
        top.add(header, BorderLayout.NORTH)
        top.add(searchArea, BorderLayout.CENTER)
        top.add(buildAreaRow(), BorderLayout.SOUTH)
        add(top, BorderLayout.NORTH)
        add(buildResultsSplitter(), BorderLayout.CENTER)
        add(buildFooter(), BorderLayout.SOUTH)
        preferredSize = JBUI.size(900, 640)
        minimumSize = JBUI.size(620, 360)

        registerShortcuts()
        reloadProfiles()
    }

    /** Fills the dialog in and searches. A null query keeps the last one, a null area keeps the current one. */
    fun start(query: String?, area: SearchArea?) {
        val text = query?.takeIf { it.isNotEmpty() }
            ?: searchField.text.ifEmpty { history.recentFindStrings.lastOrNull().orEmpty() }
        searchField.text = text
        searchField.selectAll()
        when (area) {
            is SearchArea.InDirectory -> {
                directoryField.text = area.directory.presentableUrl
                recursiveCheckbox.isSelected = area.recursive
                selectArea(AreaKind.DIRECTORY)
            }
            is SearchArea.InModule -> {
                moduleCombo.selectedModule = area.module
                selectArea(AreaKind.MODULE)
            }
            is SearchArea.InScope -> selectArea(AreaKind.SCOPE)
            SearchArea.WholeProject -> selectArea(AreaKind.PROJECT)
            null -> Unit
        }
        scheduleSearch()
    }

    fun canCloseOnDeactivation(): Boolean {
        if (project.isDisposed) return true
        if (settings.pinned || childDialogOpen) return false
        // Switching to another application, e.g. to copy the text to search, keeps the dialog.
        if (!ApplicationManager.getApplication().isActive) return false
        if (KeyboardFocusManager.getCurrentKeyboardFocusManager().focusedWindow == null) return false
        return profileCombo.isPopupVisible.not() && moduleCombo.isPopupVisible.not() &&
            scopeCombo.comboBox.isPopupVisible.not() &&
            JBPopupFactory.getInstance().getChildPopups(this).all { it.isDisposed }
    }

    // region Layout

    private fun setupSearchField() {
        searchField.emptyText.text = "Search"
        searchField.document.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = scheduleSearch()
        })
        searchArea.border = JBUI.Borders.compound(
            JBUI.Borders.customLine(JBUI.CurrentTheme.CustomFrameDecorations.separatorForeground(), 1, 0, 1, 0),
            JBUI.Borders.empty(4, 6)
        )
        searchArea.setExtraActions(
            OptionToggle(
                "Ignore W_hitespace", "Match code whatever its indentation, line breaks and spacing (plain text only)",
                IGNORE_WHITESPACE_ICON, { settings.ignoreWhitespace }, { settings.ignoreWhitespace = it },
                available = { !settings.regex } // a regex controls its own whitespace
            ),
            OptionToggle(
                "Match _Case", null, AllIcons.Actions.MatchCase, { settings.matchCase }, { settings.matchCase = it },
                AllIcons.Actions.MatchCaseHovered, AllIcons.Actions.MatchCaseSelected
            ),
            OptionToggle(
                "_Words", null, AllIcons.Actions.Words, { settings.wholeWords }, { settings.wholeWords = it },
                AllIcons.Actions.WordsHovered, AllIcons.Actions.WordsSelected
            ),
            OptionToggle(
                "Rege_x", null, AllIcons.Actions.Regex, { settings.regex }, { settings.regex = it },
                AllIcons.Actions.RegexHovered, AllIcons.Actions.RegexSelected
            )
        )
    }

    private fun buildHeader(): JComponent {
        val left = JPanel(HorizontalLayout(JBUI.scale(12)))
        left.add(JBLabel("Find in Files with Profile").apply { font = JBFont.label().asBold() })
        left.add(infoLabel)

        profileCombo.addActionListener {
            if (updating) return@addActionListener
            settings.selectedProfile = selectedProfile()?.name.orEmpty()
            scheduleSearch()
        }
        val actions = DefaultActionGroup(EditProfilesAction(), ContextFilterGroup(), PinAction())
        val toolbar = ActionManager.getInstance().createActionToolbar(PLACE, actions, true)
        toolbar.targetComponent = this
        toolbar.component.isOpaque = false
        toolbar.component.border = JBUI.Borders.empty()

        val right = JPanel(HorizontalLayout(JBUI.scale(6)))
        right.add(JBLabel("Profile:").apply {
            setDisplayedMnemonic('F')
            labelFor = profileCombo
        })
        right.add(profileCombo)
        right.add(toolbar.component)

        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.empty(6, 12, 6, 8)
            add(left, BorderLayout.WEST)
            add(right, BorderLayout.EAST)
        }
    }

    private fun buildAreaToolbar(): ActionToolbar {
        val group = DefaultActionGroup(AreaKind.entries.map { AreaToggle(it) })
        return ActionManager.getInstance().createActionToolbar(PLACE, group, true).apply {
            targetComponent = this@ProfileSearchPanel
            component.border = JBUI.Borders.empty()
        }
    }

    private fun buildAreaRow(): JComponent = JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
        border = JBUI.Borders.empty(6, 10)
        add(areaToolbar.component, BorderLayout.WEST)
        add(areaCards, BorderLayout.CENTER)
    }

    private fun setupAreaControls(contextFile: VirtualFile?) {
        moduleCombo.fillModules(project)
        val module = contextFile?.let { file ->
            ReadAction.compute<com.intellij.openapi.module.Module?, RuntimeException> { ModuleUtilCore.findModuleForFile(file, project) }
        }
        if (module != null) moduleCombo.selectedModule = module
        else if (moduleCombo.itemCount > 0) moduleCombo.selectedIndex = 0
        moduleCombo.addActionListener { scheduleSearch() }

        val directory = contextFile?.let { if (it.isDirectory) it else it.parent }
        directoryField.text = directory?.takeIf { it.isInLocalFileSystem }?.presentableUrl ?: project.basePath.orEmpty()
        directoryField.textField.document.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = scheduleSearch()
        })
        directoryField.addActionListener {
            val chosen = withChildDialog {
                FileChooser.chooseFile(FileChooserDescriptorFactory.createSingleFolderDescriptor(), this, project, selectedDirectory())
            }
            if (chosen != null) directoryField.text = chosen.presentableUrl
        }
        recursiveCheckbox.addActionListener { scheduleSearch() }

        scopeCombo.init(project, true, true, null, null)
        scopeCombo.setBrowseListener(object : ScopeChooserCombo.BrowseListener {
            override fun onBeforeBrowseStarted() {
                childDialogOpen = true
            }

            override fun onAfterBrowseFinished() {
                childDialogOpen = false
            }
        })
        scopeCombo.comboBox.addActionListener { if (areaKind == AreaKind.SCOPE) scheduleSearch() }

        areaCards.add(JPanel(), AreaKind.PROJECT.name)
        areaCards.add(moduleCombo, AreaKind.MODULE.name)
        areaCards.add(JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
            add(directoryField, BorderLayout.CENTER)
            add(recursiveCheckbox, BorderLayout.EAST)
        }, AreaKind.DIRECTORY.name)
        areaCards.add(scopeCombo, AreaKind.SCOPE.name)
    }

    private fun setupResults() {
        results.selectionMode = ListSelectionModel.SINGLE_SELECTION
        results.isFocusable = false // the search field keeps the focus and drives the selection
        results.cellRenderer = ResultRenderer(project)
        results.addListSelectionListener { if (!it.valueIsAdjusting) schedulePreview() }
        ScrollingUtil.installActions(results, searchField)
        object : DoubleClickListener() {
            override fun onDoubleClick(event: MouseEvent): Boolean {
                openSelected()
                return true
            }
        }.installOn(results)
    }

    private fun buildResultsSplitter(): JComponent {
        previewTitle.border = JBUI.Borders.empty(4, 12)
        previewContainer.add(previewTitle, BorderLayout.NORTH)
        previewContainer.add(preview, BorderLayout.CENTER)
        previewContainer.isVisible = false
        val scrollPane = ScrollPaneFactory.createScrollPane(results, SideBorder.TOP)
        scrollPane.horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
        return OnePixelSplitter(true, "hzz.helper.profile.search.splitter", 0.4f).apply {
            firstComponent = scrollPane
            secondComponent = previewContainer
        }
    }

    private fun buildFooter(): JComponent {
        val newTab = JBCheckBox("Open results in new tab", settings.openInNewTab)
        newTab.addActionListener { settings.openInNewTab = newTab.isSelected }
        openButton.addActionListener { openInFindWindow() }
        val right = JPanel(HorizontalLayout(JBUI.scale(8)))
        right.add(JBLabel(KeymapUtil.getKeystrokeText(OPEN_IN_WINDOW_KEY)).apply { foreground = UIUtil.getContextHelpForeground() })
        right.add(openButton)
        return JPanel(BorderLayout()).apply {
            border = JBUI.Borders.compound(
                JBUI.Borders.customLineTop(JBUI.CurrentTheme.CustomFrameDecorations.separatorForeground()),
                JBUI.Borders.empty(6, 12)
            )
            add(newTab, BorderLayout.WEST)
            add(right, BorderLayout.EAST)
        }
    }

    private fun registerShortcuts() {
        DumbAwareAction.create { openSelected() }
            .registerCustomShortcutSet(CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)), searchField)
        DumbAwareAction.create { openSelected() }.registerCustomShortcutSet(CommonShortcuts.getEditSource(), searchField)
        DumbAwareAction.create { openInFindWindow() }.registerCustomShortcutSet(CustomShortcutSet(OPEN_IN_WINDOW_KEY), this)
        DumbAwareAction.create { close() }.registerCustomShortcutSet(CommonShortcuts.ESCAPE, this)
    }

    // endregion

    // region Options

    private fun reloadProfiles() {
        updating = true
        try {
            profileCombo.removeAllItems()
            profileCombo.addItem(ProfileSearchRequest.ALL_FILES)
            settings.profiles.forEach { profileCombo.addItem(it.name) }
            // Falls back to all files when the profile was renamed or removed.
            val index = settings.profiles.indexOfFirst { it.name == settings.selectedProfile } + 1
            profileCombo.selectedIndex = index
            if (index == 0) settings.selectedProfile = ""
        } finally {
            updating = false
        }
    }

    private fun selectedProfile(): SearchProfile? = settings.profiles.getOrNull(profileCombo.selectedIndex - 1)

    private fun selectedDirectory(): VirtualFile? =
        LocalFileSystem.getInstance().findFileByPath(directoryField.text.trim().replace('\\', '/'))?.takeIf { it.isDirectory }

    private fun selectArea(kind: AreaKind) {
        areaKind = kind
        (areaCards.layout as CardLayout).show(areaCards, kind.name)
        areaToolbar.updateActionsAsync()
        scheduleSearch()
    }

    /** Null when the chosen area is incomplete. */
    private fun selectedArea(): SearchArea? = when (areaKind) {
        AreaKind.PROJECT -> SearchArea.WholeProject
        AreaKind.MODULE -> moduleCombo.selectedModule?.let { SearchArea.InModule(it) }
        AreaKind.DIRECTORY -> selectedDirectory()?.let { SearchArea.InDirectory(it, recursiveCheckbox.isSelected) }
        AreaKind.SCOPE -> scopeCombo.selectedScope?.let { SearchArea.InScope(it) }
    }

    private fun currentRequest(): ProfileSearchRequest? {
        val area = selectedArea() ?: return null
        return ProfileSearchRequest(
            searchField.text, settings.ignoreWhitespace, settings.matchCase, settings.wholeWords, settings.regex,
            searchContext, selectedProfile(), area
        )
    }

    private fun <T> withChildDialog(block: () -> T): T {
        childDialogOpen = true
        try {
            return block()
        } finally {
            childDialogOpen = false
        }
    }

    // endregion

    // region Search

    private fun scheduleSearch() {
        if (searchAlarm.isDisposed) return
        running?.cancel()
        searchAlarm.cancelAllRequests()
        searchAlarm.addRequest({ search() }, SEARCH_DELAY_MS, ModalityState.any())
    }

    private fun search() {
        running?.cancel()
        val request = currentRequest()
        if (request == null) {
            showMessage(if (areaKind == AreaKind.DIRECTORY) "Directory not found" else "Nothing selected to search in")
            return
        }
        if (request.isEmpty) {
            showMessage("Type to search")
            return
        }
        val model = try {
            request.toFindModel(project)
        } catch (e: PatternSyntaxException) {
            showMessage("Invalid regex: ${e.description}")
            return
        }

        openButton.isEnabled = true
        infoLabel.text = "Searching…"
        results.emptyText.text = "Searching…"
        results.setPaintBusy(true)
        val indicator = ProgressIndicatorBase()
        running = indicator
        var first = true // old results stay until the first new one arrives, which avoids flicker while typing

        ApplicationManager.getApplication().executeOnPooledThread {
            val summary = try {
                ProfileSearchRunner.search(project, model, indicator) { row ->
                    onUi(indicator) {
                        if (first) {
                            first = false
                            rows.replaceAll(listOf(row))
                            previewContainer.isVisible = true
                            results.selectedIndex = 0
                        } else {
                            rows.add(row)
                        }
                    }
                }
            } catch (_: ProcessCanceledException) {
                onUi(indicator) { scheduleSearch() } // interrupted by the platform, not by a newer search
                return@executeOnPooledThread
            } catch (e: Exception) {
                logger<ProfileSearchPanel>().error(e)
                onUi(indicator) { showMessage("Search failed: ${e.message}") }
                return@executeOnPooledThread
            }
            onUi(indicator) {
                if (summary.matches == 0) {
                    showMessage("Nothing found", searchable = true)
                } else {
                    results.setPaintBusy(false)
                    val more = if (summary.limited) "+" else ""
                    infoLabel.text = "${summary.matches}$more matches in ${summary.files}$more files"
                }
            }
        }
    }

    /** Runs [block] on the UI thread unless a newer search has replaced the one of [indicator]. */
    private fun onUi(indicator: ProgressIndicator, block: () -> Unit) =
        ApplicationManager.getApplication().invokeLater({
            if (running === indicator && !indicator.isCanceled) block()
        }, ModalityState.any())

    private fun showMessage(message: String, searchable: Boolean = false) {
        rows.removeAll()
        previewContainer.isVisible = false
        results.setPaintBusy(false)
        results.emptyText.text = message
        infoLabel.text = ""
        openButton.isEnabled = searchable
    }

    private fun schedulePreview() {
        if (previewAlarm.isDisposed) return
        previewAlarm.cancelAllRequests()
        previewAlarm.addRequest({
            val row = results.selectedValue
            previewTitle.clear()
            if (row != null) {
                previewTitle.append(row.file.name)
                previewTitle.append("  ${displayFolder(project, row.file)}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            }
            preview.updateLayout(project, row?.usages?.filter { it.isValid })
        }, PREVIEW_DELAY_MS, ModalityState.stateForComponent(this))
    }

    private fun openSelected() {
        val row = results.selectedValue ?: return
        val usage = row.usages.firstOrNull() ?: return
        rememberQuery()
        val offset = usage.navigationOffset
        if (!settings.pinned) close()
        OpenFileDescriptor(project, row.file, offset).navigate(true)
    }

    private fun openInFindWindow() {
        val request = currentRequest()?.takeIf { !it.isEmpty && openButton.isEnabled } ?: return
        rememberQuery()
        if (!settings.pinned) close()
        try {
            ProfileSearchRunner.openInFindWindow(project, request, settings.openInNewTab)
        } catch (e: PatternSyntaxException) {
            showMessage("Invalid regex: ${e.description}")
        }
    }

    private fun rememberQuery() = history.addStringToFind(searchField.text)

    // endregion

    // region Actions

    private inner class OptionToggle(
        text: String, description: String?, icon: Icon,
        private val get: () -> Boolean, private val set: (Boolean) -> Unit,
        hovered: Icon? = null, selected: Icon? = null,
        private val available: () -> Boolean = { true }
    ) : DumbAwareToggleAction(text, description, icon) {
        init {
            hovered?.let { templatePresentation.hoveredIcon = it }
            selected?.let { templatePresentation.selectedIcon = it }
            ActionUtil.getMnemonicAsShortcut(this)?.let { registerCustomShortcutSet(it, this@ProfileSearchPanel) }
        }

        override fun getActionUpdateThread() = ActionUpdateThread.EDT

        override fun update(e: AnActionEvent) {
            super.update(e)
            e.presentation.isEnabled = available()
        }

        override fun isSelected(e: AnActionEvent): Boolean = get() && available()

        override fun setSelected(e: AnActionEvent, state: Boolean) {
            set(state)
            searchArea.updateExtraActions()
            scheduleSearch()
        }
    }

    private inner class AreaToggle(private val kind: AreaKind) : DumbAwareToggleAction(kind.label) {
        init {
            templatePresentation.putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true)
            ActionUtil.getMnemonicAsShortcut(this)?.let { registerCustomShortcutSet(it, this@ProfileSearchPanel) }
        }

        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun isSelected(e: AnActionEvent): Boolean = areaKind == kind
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            if (state) selectArea(kind)
        }
    }

    private inner class EditProfilesAction :
        DumbAwareAction("Edit Search Profiles…", "Create, copy and change search profiles", AllIcons.General.GearPlain) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun actionPerformed(e: AnActionEvent) {
            withChildDialog {
                ShowSettingsUtil.getInstance().editConfigurable(this@ProfileSearchPanel, ProfileSearchConfigurable())
            }
            reloadProfiles()
            scheduleSearch()
            searchField.requestFocusInWindow()
        }
    }

    /** Same choices as the platform's filter button: comments, string literals or anywhere. */
    private inner class ContextFilterGroup : DefaultActionGroup("Filter Search Results", true) {
        private val icon = BadgeIconSupplier(AllIcons.General.Filter)

        init {
            templatePresentation.icon = AllIcons.General.Filter
            templatePresentation.putClientProperty(ActionUtil.HIDE_DROPDOWN_ICON, true)
            FindModel.SearchContext.entries.forEach { add(ContextToggle(it)) }
        }

        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun update(e: AnActionEvent) {
            e.presentation.icon = icon.getLiveIndicatorIcon(searchContext != FindModel.SearchContext.ANY)
        }
    }

    private inner class ContextToggle(private val context: FindModel.SearchContext) :
        DumbAwareToggleAction(FindInProjectUtil.getPresentableName(context)) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun isSelected(e: AnActionEvent): Boolean = searchContext == context
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            if (!state) return
            searchContext = context
            scheduleSearch()
        }
    }

    private inner class PinAction :
        DumbAwareToggleAction("Pin Window", "Keep the window open when it loses focus", AllIcons.General.Pin_tab) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun isSelected(e: AnActionEvent): Boolean = settings.pinned
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            settings.pinned = state
        }
    }

    // endregion

    private class ResultRenderer(private val project: Project) : JPanel(BorderLayout(JBUI.scale(12), 0)), ListCellRenderer<ProfileSearchRow> {
        private val code = SimpleColoredComponent()
        private val location = SimpleColoredComponent()

        init {
            border = JBUI.Borders.empty(2, 12)
            code.isOpaque = false
            location.isOpaque = false
            add(code, BorderLayout.CENTER)
            add(location, BorderLayout.EAST)
        }

        override fun getListCellRendererComponent(
            list: JList<out ProfileSearchRow>, row: ProfileSearchRow, index: Int, selected: Boolean, focused: Boolean
        ): Component {
            background = UIUtil.getListBackground(selected, true)
            val selectedText = SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, UIUtil.getListForeground(true, true))
            code.clear()
            row.chunks.forEach {
                val syntax = it.simpleAttributesIgnoreBackground
                // Syntax colors are unreadable on the selection background.
                code.append(it.text, if (selected) SimpleTextAttributes(syntax.style, selectedText.fgColor) else syntax)
            }
            location.clear()
            location.append(row.file.name, if (selected) selectedText else SimpleTextAttributes.GRAYED_ATTRIBUTES)
            location.append(" ${row.line + 1}", if (selected) selectedText else SimpleTextAttributes.GRAYED_ATTRIBUTES)
            toolTipText = "${displayFolder(project, row.file)}/${row.file.name}"
            return this
        }
    }

    private companion object {
        const val PLACE = "HzzHelperProfileSearch"
        const val SEARCH_DELAY_MS = 150
        const val PREVIEW_DELAY_MS = 50
        val IGNORE_WHITESPACE_ICON = IconLoader.getIcon("/icons/ignoreWhitespace.svg", ProfileSearchPanel::class.java)
        val OPEN_IN_WINDOW_KEY: KeyStroke = KeyStroke.getKeyStroke(
            KeyEvent.VK_ENTER, if (SystemInfo.isMac) InputEvent.META_DOWN_MASK else InputEvent.CTRL_DOWN_MASK
        )

        /** Folder relative to the project, or the full path when outside of it. */
        fun displayFolder(project: Project, file: VirtualFile): String =
            file.parent?.path.orEmpty().removePrefix(project.basePath.orEmpty()).removePrefix("/")
    }
}
