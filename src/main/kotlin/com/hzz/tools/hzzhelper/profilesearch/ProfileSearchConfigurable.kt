package com.hzz.tools.hzzhelper.profilesearch

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.ui.ComboBox
import com.intellij.ui.CollectionListModel
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.JBColor
import com.intellij.ui.JBSplitter
import com.intellij.ui.TableUtil
import com.intellij.ui.ToolbarDecorator
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBTextField
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.util.regex.PatternSyntaxException
import javax.swing.DefaultCellEditor
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.event.DocumentEvent
import javax.swing.table.AbstractTableModel

/** Editor of search profiles. It works on copies which are written to the settings on apply. */
class ProfileSearchConfigurable : Configurable {
    internal val profiles = CollectionListModel<SearchProfile>()
    internal val list = JBList(profiles)
    internal val nameField = JBTextField()
    private val filters = FilterTableModel()
    private val table = JBTable(filters)
    private val testField = JBTextField()
    private val testResult = JBLabel()
    private var detail: JPanel? = null
    private var loading = false

    override fun getDisplayName(): String = "Hzz-helper Search Profiles"

    override fun createComponent(): JComponent {
        list.selectionMode = ListSelectionModel.SINGLE_SELECTION
        list.cellRenderer = object : ColoredListCellRenderer<SearchProfile>() {
            override fun customizeCellRenderer(
                list: JList<out SearchProfile>, profile: SearchProfile, index: Int, selected: Boolean, hasFocus: Boolean
            ) {
                append(profile.name.ifBlank { "<no name>" })
            }
        }
        list.emptyText.text = "No profiles"
        list.addListSelectionListener { if (!it.valueIsAdjusting) loadSelected() }

        nameField.emptyText.text = "Short name shown in the search dialog"
        nameField.document.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) {
                if (loading) return
                list.selectedValue?.name = nameField.text
                list.repaint()
            }
        })

        table.putClientProperty("terminateEditOnFocusLost", true)
        table.emptyText.text = "No filters: every file is searched"
        table.setShowGrid(false)
        val typeColumn = table.columnModel.getColumn(0)
        typeColumn.cellEditor = DefaultCellEditor(ComboBox(PathFilterType.entries.toTypedArray()))
        typeColumn.preferredWidth = JBUI.scale(110)
        typeColumn.maxWidth = JBUI.scale(140)
        filters.addTableModelListener { updateTestResult() }

        testField.emptyText.text = "/internal/service/user_test.go"
        testField.document.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = updateTestResult()
        })

        val listPanel = ToolbarDecorator.createDecorator(list)
            .setAddAction { insert(SearchProfile(uniqueName("New profile"))) }
            .addExtraAction(object : DumbAwareAction("Copy Profile", "Create a new profile from the selected one", AllIcons.Actions.Copy) {
                override fun getActionUpdateThread() = ActionUpdateThread.EDT
                override fun update(e: AnActionEvent) {
                    e.presentation.isEnabled = list.selectedValue != null
                }
                override fun actionPerformed(e: AnActionEvent) = copySelected()
            })
            .createPanel()

        val filterPanel = ToolbarDecorator.createDecorator(table)
            .setAddAction {
                TableUtil.stopEditing(table)
                filters.add(PathFilter())
                val row = filters.rowCount - 1
                table.setRowSelectionInterval(row, row)
                TableUtil.editCellAt(table, row, 1)
            }
            .createPanel()

        val help = JBLabel(
            "<html>Regexes are searched in the path from the project root, such as <code>/pkg/user.go</code>. " +
                "A file is searched when it matches any whitelist regex (or there is none) and no blacklist regex.</html>"
        ).apply { foreground = UIUtil.getContextHelpForeground() }

        val detail = FormBuilder.createFormBuilder()
            .addLabeledComponent("Name:", nameField)
            .addComponentFillVertically(JPanel(BorderLayout(0, JBUI.scale(6))).apply {
                add(help, BorderLayout.NORTH)
                add(filterPanel, BorderLayout.CENTER)
            }, JBUI.scale(6))
            .addLabeledComponent("Test path:", testField)
            .addComponentToRightColumn(testResult)
            .panel
        detail.border = JBUI.Borders.emptyLeft(8)
        this.detail = detail

        loadSelected()
        return JBSplitter(false, 0.3f).apply {
            firstComponent = listPanel
            secondComponent = detail
            preferredSize = JBUI.size(760, 420)
        }
    }

    internal fun copySelected() {
        TableUtil.stopEditing(table)
        val source = list.selectedValue ?: return
        insert(source.deepCopy(uniqueName("${source.name} copy")))
        nameField.requestFocusInWindow()
        nameField.selectAll()
    }

    private fun insert(profile: SearchProfile) {
        TableUtil.stopEditing(table)
        val index = if (list.selectedIndex < 0) profiles.size else list.selectedIndex + 1
        profiles.add(index, profile)
        list.selectedIndex = index
    }

    private fun uniqueName(base: String): String {
        val used = profiles.items.map { it.name }.toSet()
        return generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }.first { it !in used }
    }

    private fun loadSelected() {
        TableUtil.stopEditing(table) // still bound to the previous profile's filters
        val profile = list.selectedValue
        loading = true
        try {
            nameField.text = profile?.name.orEmpty()
        } finally {
            loading = false
        }
        filters.show(profile?.filters)
        detail?.let { UIUtil.setEnabled(it, profile != null, true) }
    }

    private fun updateTestResult() {
        val profile = list.selectedValue
        val path = testField.text.trim()
        if (profile == null || path.isEmpty()) {
            testResult.text = " "
            return
        }
        val accepted = try {
            profile.compile().accepts("/" + path.removePrefix("/"))
        } catch (e: PatternSyntaxException) {
            testResult.text = "Invalid regex: ${e.pattern}"
            testResult.foreground = JBColor.RED
            return
        }
        testResult.text = if (accepted) "Searched" else "Skipped"
        testResult.foreground = if (accepted) JBColor.namedColor("Label.successForeground", JBColor.GREEN.darker()) else JBColor.RED
    }

    override fun isModified(): Boolean = profiles.items != ProfileSearchSettingsState.getInstance().profiles

    override fun apply() {
        TableUtil.stopEditing(table)
        val names = mutableSetOf<String>()
        for (profile in profiles.items) {
            profile.name = profile.name.trim()
            if (profile.name.isEmpty()) throw ConfigurationException("Every search profile needs a name.")
            if (profile.name == ProfileSearchRequest.ALL_FILES) {
                throw ConfigurationException("\"${profile.name}\" is the built-in choice without filters. Use another name.")
            }
            if (!names.add(profile.name)) throw ConfigurationException("Two search profiles are named \"${profile.name}\".")
            try {
                profile.compile()
            } catch (e: PatternSyntaxException) {
                throw ConfigurationException("Invalid regex in \"${profile.name}\": ${e.message}")
            }
        }
        ProfileSearchSettingsState.getInstance().profiles = profiles.items.mapTo(mutableListOf()) { it.deepCopy() }
    }

    override fun reset() {
        TableUtil.stopEditing(table)
        val state = ProfileSearchSettingsState.getInstance()
        val selected = list.selectedValue?.name ?: state.selectedProfile
        profiles.replaceAll(state.profiles.map { it.deepCopy() })
        if (!profiles.isEmpty) list.selectedIndex = profiles.items.indexOfFirst { it.name == selected }.coerceAtLeast(0)
        loadSelected()
    }

    override fun disposeUIResources() {
        detail = null
    }

    /** Edits the filters of the shown profile in place. */
    private class FilterTableModel : AbstractTableModel(), com.intellij.util.ui.EditableModel {
        private var filters: MutableList<PathFilter> = mutableListOf()

        fun show(filters: MutableList<PathFilter>?) {
            this.filters = filters ?: mutableListOf()
            fireTableDataChanged()
        }

        fun add(filter: PathFilter) {
            filters.add(filter)
            fireTableRowsInserted(filters.lastIndex, filters.lastIndex)
        }

        override fun addRow() = add(PathFilter())

        override fun removeRow(index: Int) {
            filters.removeAt(index)
            fireTableRowsDeleted(index, index)
        }

        override fun exchangeRows(oldIndex: Int, newIndex: Int) {
            filters.add(newIndex, filters.removeAt(oldIndex))
            fireTableRowsUpdated(minOf(oldIndex, newIndex), maxOf(oldIndex, newIndex))
        }

        override fun canExchangeRows(oldIndex: Int, newIndex: Int): Boolean = true
        override fun getRowCount(): Int = filters.size
        override fun getColumnCount(): Int = 2
        override fun getColumnName(column: Int): String = if (column == 0) "Type" else "Path regex"
        override fun isCellEditable(row: Int, column: Int): Boolean = true
        override fun getValueAt(row: Int, column: Int): Any = filters[row].let { if (column == 0) it.type else it.regex }

        override fun setValueAt(value: Any?, row: Int, column: Int) {
            val filter = filters.getOrNull(row) ?: return
            if (column == 0) filter.type = value as? PathFilterType ?: return
            else filter.regex = value?.toString().orEmpty()
            fireTableCellUpdated(row, column)
        }
    }
}
