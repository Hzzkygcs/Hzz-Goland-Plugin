package com.hzz.tools.hzzhelper.profilesearch

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.util.xmlb.XmlSerializerUtil
import com.intellij.util.xmlb.annotations.XCollection

@State(
    name = "com.hzz.tools.hzzhelper.profilesearch.ProfileSearchSettingsState",
    storages = [Storage("HzzHelperProfileSearch.xml")]
)
class ProfileSearchSettingsState : PersistentStateComponent<ProfileSearchSettingsState> {
    @get:XCollection(propertyElementName = "profiles")
    var profiles: MutableList<SearchProfile> = defaultProfiles()

    // Last used dialog options
    var selectedProfile: String = ""
    var ignoreWhitespace: Boolean = true
    var matchCase: Boolean = false
    var wholeWords: Boolean = false
    var regex: Boolean = false
    var openInNewTab: Boolean = false
    var pinned: Boolean = false

    override fun getState(): ProfileSearchSettingsState = this

    override fun loadState(state: ProfileSearchSettingsState) {
        XmlSerializerUtil.copyBean(state, this)
    }

    companion object {
        fun getInstance(): ProfileSearchSettingsState =
            ApplicationManager.getApplication().getService(ProfileSearchSettingsState::class.java)

        fun defaultProfiles(): MutableList<SearchProfile> = mutableListOf(
            SearchProfile("Go", mutableListOf(PathFilter(PathFilterType.WHITELIST, """\.go$"""))),
            SearchProfile(
                "Go (no tests/mocks)",
                mutableListOf(
                    PathFilter(PathFilterType.WHITELIST, """\.go$"""),
                    PathFilter(PathFilterType.BLACKLIST, """_test\.go$"""),
                    PathFilter(PathFilterType.BLACKLIST, """(?i)/mocks?/"""),
                    PathFilter(PathFilterType.BLACKLIST, """(?i)/(mock_[^/]*|[^/]*_mocks?)\.go$"""),
                )
            ),
            SearchProfile("Go tests", mutableListOf(PathFilter(PathFilterType.WHITELIST, """_test\.go$"""))),
        )
    }
}
