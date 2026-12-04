package com.hzz.tools.hzzhelper.stringnav

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.util.xmlb.XmlSerializerUtil
import com.intellij.util.xmlb.annotations.XCollection

@State(
    name = "com.hzz.tools.hzzhelper.stringnav.StringLiteralNavSettingsState",
    storages = [Storage("HzzHelperStringLiteralNav.xml")]
)
class StringLiteralNavSettingsState : PersistentStateComponent<StringLiteralNavSettingsState> {
    var featureEnabled: Boolean = true
    var matchMode: StringMatchMode = StringMatchMode.EXACT
    var matchCase: Boolean = true

    val matchOptions: StringMatchOptions get() = StringMatchOptions(matchMode, matchCase)

    @XCollection(propertyElementName = "rules")
    var rules: MutableList<StringLiteralNavRule> = mutableListOf()

    override fun getState(): StringLiteralNavSettingsState = this

    override fun loadState(state: StringLiteralNavSettingsState) {
        XmlSerializerUtil.copyBean(state, this)
    }

    companion object {
        fun getInstance(): StringLiteralNavSettingsState =
            ApplicationManager.getApplication().getService(StringLiteralNavSettingsState::class.java)
    }
}
