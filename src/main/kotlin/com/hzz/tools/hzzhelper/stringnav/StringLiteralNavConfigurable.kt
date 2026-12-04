package com.hzz.tools.hzzhelper.stringnav

import com.intellij.openapi.options.Configurable
import com.intellij.openapi.ui.ComboBox
import com.intellij.ui.JBSplitter
import com.intellij.ui.ToolbarDecorator
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBTextField
import java.awt.BorderLayout
import java.awt.Color
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import javax.swing.*
import javax.swing.border.TitledBorder
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import java.util.regex.PatternSyntaxException

class StringLiteralNavConfigurable : Configurable {

    private var mainPanel: JPanel? = null
    private val featureEnabledCheckbox = JBCheckBox("Enable String Literal Navigation")
    private val matchModeCombo = ComboBox(StringMatchMode.entries.toTypedArray())
    private val matchCaseCheckbox = JBCheckBox("Match case")
    private val listModel = DefaultListModel<StringLiteralNavRule>()
    private val rulesList = JBList(listModel)

    // Detail panel fields
    private val nameField = JBTextField()
    private val enabledCheckbox = JBCheckBox("Enabled")
    private val viceVersaCheckbox = JBCheckBox("Vice-versa (also navigate in reverse direction)")

    private val sourceGlobField = JBTextField()
    private val sourceRegexField = JBTextField()
    private val sourceTestField = JBTextField()
    private val sourceTestResultLabel = JLabel("Type in Test field to check regex")

    private val targetGlobField = JBTextField()
    private val targetRegexField = JBTextField()
    private val targetTestField = JBTextField()
    private val targetTestResultLabel = JLabel("Type in Test field to check regex")

    private var dirty = false
    private var updatingDetail = false

    /** Rule shown in the detail panel. The list selection has already moved on when its listener runs. */
    private var editedRule: StringLiteralNavRule? = null

    override fun getDisplayName(): String = "Hzz-helper String Literal Navigation"

    override fun createComponent(): JComponent {
        setupListRenderer()
        setupDetailListeners()
        setupTestFieldListeners()

        val listPanel = buildListPanel()
        val detailPanel = buildDetailPanel()

        val splitter = JBSplitter(false, 0.35f)
        splitter.firstComponent = listPanel
        splitter.secondComponent = detailPanel

        val panel = JPanel(BorderLayout(0, 8))
        val matchModePanel = JPanel(java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 4, 0))
        matchModePanel.add(JBLabel("When no rule matches, find other string literals by:"))
        matchModePanel.add(matchModeCombo)
        matchModePanel.add(matchCaseCheckbox)
        val topPanel = JPanel(BorderLayout(0, 4))
        topPanel.add(featureEnabledCheckbox, BorderLayout.NORTH)
        topPanel.add(matchModePanel, BorderLayout.CENTER)
        topPanel.add(
            JBLabel("To exclude files such as mocks and tests, set Blacklist Regex in Tools > Hzz-helper Smart GoTo."),
            BorderLayout.SOUTH
        )
        panel.add(topPanel, BorderLayout.NORTH)
        panel.add(splitter, BorderLayout.CENTER)

        featureEnabledCheckbox.addItemListener { dirty = true }
        matchModeCombo.addItemListener { dirty = true }
        matchCaseCheckbox.addItemListener { dirty = true }

        rulesList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        rulesList.addListSelectionListener {
            if (!it.valueIsAdjusting) {
                flushDetailToEditedRule()
                loadDetailFromSelected()
            }
        }

        updateDetailEnabled()
        mainPanel = panel
        return panel
    }

    private fun setupListRenderer() {
        rulesList.cellRenderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(
                list: JList<*>, value: Any?, index: Int,
                isSelected: Boolean, cellHasFocus: Boolean
            ): java.awt.Component {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus)
                val rule = value as? StringLiteralNavRule
                if (rule != null) {
                    text = if (rule.enabled) rule.name else "[disabled] ${rule.name}"
                    foreground = if (isSelected) list.selectionForeground
                    else if (!rule.enabled) Color.GRAY
                    else list.foreground
                }
                return this
            }
        }
    }

    private fun buildListPanel(): JPanel {
        val decorator = ToolbarDecorator.createDecorator(rulesList)
            .setAddAction {
                val rule = StringLiteralNavRule()
                listModel.addElement(rule)
                rulesList.selectedIndex = listModel.size - 1
                dirty = true
            }
            .setRemoveAction {
                val idx = rulesList.selectedIndex
                if (idx >= 0) {
                    listModel.removeElementAt(idx)
                    if (listModel.size > 0) {
                        rulesList.selectedIndex = minOf(idx, listModel.size - 1)
                    }
                    loadDetailFromSelected()
                    dirty = true
                }
            }
            .setMoveUpAction {
                val idx = rulesList.selectedIndex
                if (idx > 0) {
                    val rule = listModel.remove(idx)
                    listModel.insertElementAt(rule, idx - 1)
                    rulesList.selectedIndex = idx - 1
                    dirty = true
                }
            }
            .setMoveDownAction {
                val idx = rulesList.selectedIndex
                if (idx >= 0 && idx < listModel.size - 1) {
                    val rule = listModel.remove(idx)
                    listModel.insertElementAt(rule, idx + 1)
                    rulesList.selectedIndex = idx + 1
                    dirty = true
                }
            }
        return decorator.createPanel()
    }

    private fun buildDetailPanel(): JPanel {
        val panel = JPanel(GridBagLayout())
        val gbc = GridBagConstraints()
        gbc.fill = GridBagConstraints.HORIZONTAL
        gbc.weightx = 1.0
        gbc.insets = Insets(2, 4, 2, 4)

        var row = 0

        // Name
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 1; gbc.weightx = 0.0
        panel.add(JBLabel("Name:"), gbc)
        gbc.gridx = 1; gbc.weightx = 1.0
        panel.add(nameField, gbc)
        row++

        // Enabled + ViceVersa checkboxes
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2; gbc.weightx = 1.0
        val checkPanel = JPanel(java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0))
        checkPanel.add(enabledCheckbox)
        checkPanel.add(Box.createHorizontalStrut(16))
        checkPanel.add(viceVersaCheckbox)
        panel.add(checkPanel, gbc)
        row++

        // Source condition
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2
        panel.add(buildConditionPanel("Source Condition", sourceGlobField, sourceRegexField, sourceTestField, sourceTestResultLabel), gbc)
        row++

        // Target condition
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2
        panel.add(buildConditionPanel("Target Condition", targetGlobField, targetRegexField, targetTestField, targetTestResultLabel), gbc)
        row++

        // Filler
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2; gbc.weighty = 1.0
        gbc.fill = GridBagConstraints.BOTH
        panel.add(JPanel(), gbc)

        return panel
    }

    private fun buildConditionPanel(
        title: String,
        globField: JBTextField,
        regexField: JBTextField,
        testField: JBTextField,
        testResultLabel: JLabel
    ): JPanel {
        val panel = JPanel(GridBagLayout())
        panel.border = TitledBorder(title)
        val gbc = GridBagConstraints()
        gbc.fill = GridBagConstraints.HORIZONTAL
        gbc.insets = Insets(2, 4, 2, 4)

        globField.emptyText.setText("e.g. **/*.go  (blank = match all files)")
        regexField.emptyText.setText("e.g. myPattern")
        testField.emptyText.setText("Type sample text to test the regex")

        var row = 0

        gbc.gridx = 0; gbc.gridy = row; gbc.weightx = 0.0
        panel.add(JBLabel("File Glob:"), gbc)
        gbc.gridx = 1; gbc.weightx = 1.0
        panel.add(globField, gbc)
        row++

        gbc.gridx = 0; gbc.gridy = row; gbc.weightx = 0.0
        panel.add(JBLabel("Regex:"), gbc)
        gbc.gridx = 1; gbc.weightx = 1.0
        panel.add(regexField, gbc)
        row++

        gbc.gridx = 0; gbc.gridy = row; gbc.weightx = 0.0
        panel.add(JBLabel("Test:"), gbc)
        gbc.gridx = 1; gbc.weightx = 1.0
        panel.add(testField, gbc)
        row++

        gbc.gridx = 1; gbc.gridy = row; gbc.weightx = 1.0
        panel.add(testResultLabel, gbc)

        return panel
    }

    private fun setupDetailListeners() {
        val markDirty = DocumentListener {
            if (!updatingDetail) dirty = true
        }
        nameField.document.addDocumentListener(markDirty)
        sourceGlobField.document.addDocumentListener(markDirty)
        sourceRegexField.document.addDocumentListener(markDirty)
        targetGlobField.document.addDocumentListener(markDirty)
        targetRegexField.document.addDocumentListener(markDirty)
        enabledCheckbox.addItemListener { if (!updatingDetail) { dirty = true; rulesList.repaint() } }
        viceVersaCheckbox.addItemListener { if (!updatingDetail) dirty = true }
    }

    private fun setupTestFieldListeners() {
        fun updateTestResult(regexField: JBTextField, testField: JBTextField, label: JLabel) {
            val regexText = regexField.text
            val testText = testField.text
            if (testText.isEmpty()) {
                label.text = "Type in Test field to check regex"
                label.foreground = UIManager.getColor("Label.foreground")
                return
            }
            if (regexText.isBlank()) {
                label.text = "Matches (blank regex matches anything)"
                label.foreground = Color(0, 128, 0)
                return
            }
            try {
                val matched = Regex(regexText).containsMatchIn(testText)
                label.text = if (matched) "Matches" else "No match"
                label.foreground = if (matched) Color(0, 128, 0) else Color.RED
            } catch (_: PatternSyntaxException) {
                label.text = "Invalid regex"
                label.foreground = Color.ORANGE
            }
        }

        val sourceListener = object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = updateTestResult(sourceRegexField, sourceTestField, sourceTestResultLabel)
            override fun removeUpdate(e: DocumentEvent) = updateTestResult(sourceRegexField, sourceTestField, sourceTestResultLabel)
            override fun changedUpdate(e: DocumentEvent) = updateTestResult(sourceRegexField, sourceTestField, sourceTestResultLabel)
        }
        sourceTestField.document.addDocumentListener(sourceListener)
        sourceRegexField.document.addDocumentListener(sourceListener)

        val targetListener = object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = updateTestResult(targetRegexField, targetTestField, targetTestResultLabel)
            override fun removeUpdate(e: DocumentEvent) = updateTestResult(targetRegexField, targetTestField, targetTestResultLabel)
            override fun changedUpdate(e: DocumentEvent) = updateTestResult(targetRegexField, targetTestField, targetTestResultLabel)
        }
        targetTestField.document.addDocumentListener(targetListener)
        targetRegexField.document.addDocumentListener(targetListener)
    }

    private fun flushDetailToEditedRule() {
        val rule = editedRule ?: return
        rule.name = nameField.text.ifBlank { "New Rule" }
        rule.enabled = enabledCheckbox.isSelected
        rule.viceVersa = viceVersaCheckbox.isSelected
        rule.sourceCondition.fileGlob = sourceGlobField.text
        rule.sourceCondition.regex = sourceRegexField.text
        rule.targetCondition.fileGlob = targetGlobField.text
        rule.targetCondition.regex = targetRegexField.text
    }

    private fun loadDetailFromSelected() {
        val idx = rulesList.selectedIndex
        editedRule = if (idx in 0 until listModel.size) listModel.getElementAt(idx) else null
        updatingDetail = true
        try {
            if (idx < 0 || idx >= listModel.size) {
                nameField.text = ""
                enabledCheckbox.isSelected = true
                viceVersaCheckbox.isSelected = false
                sourceGlobField.text = ""
                sourceRegexField.text = ""
                sourceTestField.text = ""
                targetGlobField.text = ""
                targetRegexField.text = ""
                targetTestField.text = ""
            } else {
                val rule = listModel.getElementAt(idx)
                nameField.text = rule.name
                enabledCheckbox.isSelected = rule.enabled
                viceVersaCheckbox.isSelected = rule.viceVersa
                sourceGlobField.text = rule.sourceCondition.fileGlob
                sourceRegexField.text = rule.sourceCondition.regex
                sourceTestField.text = ""
                targetGlobField.text = rule.targetCondition.fileGlob
                targetRegexField.text = rule.targetCondition.regex
                targetTestField.text = ""
            }
        } finally {
            updatingDetail = false
        }
        updateDetailEnabled()
    }

    private fun updateDetailEnabled() {
        val hasSelection = rulesList.selectedIndex >= 0
        nameField.isEnabled = hasSelection
        enabledCheckbox.isEnabled = hasSelection
        viceVersaCheckbox.isEnabled = hasSelection
        sourceGlobField.isEnabled = hasSelection
        sourceRegexField.isEnabled = hasSelection
        sourceTestField.isEnabled = hasSelection
        targetGlobField.isEnabled = hasSelection
        targetRegexField.isEnabled = hasSelection
        targetTestField.isEnabled = hasSelection
    }

    override fun isModified(): Boolean = dirty

    override fun apply() {
        flushDetailToEditedRule()
        rulesList.repaint()
        val state = StringLiteralNavSettingsState.getInstance()
        state.featureEnabled = featureEnabledCheckbox.isSelected
        state.matchMode = matchModeCombo.item
        state.matchCase = matchCaseCheckbox.isSelected
        state.rules = (0 until listModel.size).map { listModel.getElementAt(it).copy() }.toMutableList()
        dirty = false
    }

    override fun reset() {
        val state = StringLiteralNavSettingsState.getInstance()
        featureEnabledCheckbox.isSelected = state.featureEnabled
        matchModeCombo.item = state.matchMode
        matchCaseCheckbox.isSelected = state.matchCase
        val selected = rulesList.selectedIndex
        editedRule = null // discard unsaved edits instead of flushing them
        listModel.clear()
        state.rules.forEach { listModel.addElement(it.copy()) }
        if (listModel.size > 0) rulesList.selectedIndex = selected.coerceIn(0, listModel.size - 1)
        loadDetailFromSelected()
        dirty = false
    }

    override fun disposeUIResources() {
        mainPanel = null
    }
}

private fun DocumentListener(block: (DocumentEvent) -> Unit): DocumentListener =
    object : DocumentListener {
        override fun insertUpdate(e: DocumentEvent) = block(e)
        override fun removeUpdate(e: DocumentEvent) = block(e)
        override fun changedUpdate(e: DocumentEvent) = block(e)
    }
