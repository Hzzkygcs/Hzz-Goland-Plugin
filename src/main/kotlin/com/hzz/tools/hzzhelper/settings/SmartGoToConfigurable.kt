package com.hzz.tools.hzzhelper.settings

import com.intellij.openapi.options.Configurable
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComponent
import javax.swing.JPanel

class SmartGoToConfigurable : Configurable {
    private var myMainPanel: JPanel? = null
    private val myRegexTextField = JBTextField()

    override fun getDisplayName(): String {
        return "Hzz-helper Smart GoTo"
    }

    override fun getPreferredFocusedComponent(): JComponent {
        return myRegexTextField
    }

    override fun createComponent(): JComponent? {
        myMainPanel = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("Implementation Filter Regex: "), myRegexTextField, 1, false)
            .addComponentFillVertically(JPanel(), 0)
            .panel
        return myMainPanel
    }

    override fun isModified(): Boolean {
        val settings = SmartGoToSettingsState.getInstance()
        return myRegexTextField.text != settings.implementationFilterRegex
    }

    override fun apply() {
        val settings = SmartGoToSettingsState.getInstance()
        settings.implementationFilterRegex = myRegexTextField.text
    }

    override fun reset() {
        val settings = SmartGoToSettingsState.getInstance()
        myRegexTextField.text = settings.implementationFilterRegex
    }

    override fun disposeUIResources() {
        myMainPanel = null
    }
}
