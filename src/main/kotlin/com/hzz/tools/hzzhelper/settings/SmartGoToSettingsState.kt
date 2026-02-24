package com.hzz.tools.hzzhelper.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.util.xmlb.XmlSerializerUtil

@State(
    name = "com.hzz.tools.hzzhelper.settings.SmartGoToSettingsState",
    storages = [Storage("HzzHelperSmartGoToPlugin.xml")]
)
class SmartGoToSettingsState : PersistentStateComponent<SmartGoToSettingsState> {
    var implementationFilterRegex: String = ".*"
    var implementationBlacklistRegex: String = "mock"

    override fun getState(): SmartGoToSettingsState {
        return this
    }

    override fun loadState(state: SmartGoToSettingsState) {
        XmlSerializerUtil.copyBean(state, this)
    }

    companion object {
        fun getInstance(): SmartGoToSettingsState {
            return ApplicationManager.getApplication().getService(SmartGoToSettingsState::class.java)
        }
    }
}
