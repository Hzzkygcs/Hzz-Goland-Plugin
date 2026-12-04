package com.hzz.tools.hzzhelper.settings

import com.intellij.openapi.options.Configurable
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import javax.swing.JComponent
import javax.swing.JPanel

class SmartGoToConfigurable : Configurable {
    private var myMainPanel: JPanel? = null
    private val myWhitelistTextField = JBTextField()
    private val myBlacklistTextField = JBTextField()

    override fun getDisplayName(): String {
        return "Hzz-helper Smart GoTo"
    }

    override fun getPreferredFocusedComponent(): JComponent {
        return myWhitelistTextField
    }

    override fun createComponent(): JComponent? {
        myMainPanel = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("Implementation Whitelist Regex: "), myWhitelistTextField, 1, false)
            .addLabeledComponent(JBLabel("Blacklist Regex (implementations and string literals): "), myBlacklistTextField, 1, false)
            .addComponentFillVertically(JPanel(), 0)
            .panel
        return myMainPanel
    }

    override fun isModified(): Boolean {
        val settings = SmartGoToSettingsState.getInstance()
        return myWhitelistTextField.text != settings.implementationFilterRegex ||
                myBlacklistTextField.text != settings.implementationBlacklistRegex
    }

    override fun apply() {
        val settings = SmartGoToSettingsState.getInstance()
        settings.implementationFilterRegex = myWhitelistTextField.text
        settings.implementationBlacklistRegex = myBlacklistTextField.text
    }

    override fun reset() {
        val settings = SmartGoToSettingsState.getInstance()
        myWhitelistTextField.text = settings.implementationFilterRegex
        myBlacklistTextField.text = settings.implementationBlacklistRegex
    }

    override fun disposeUIResources() {
        myMainPanel = null
    }
}
