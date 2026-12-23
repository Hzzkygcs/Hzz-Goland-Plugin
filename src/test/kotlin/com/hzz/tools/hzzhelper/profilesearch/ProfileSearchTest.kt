package com.hzz.tools.hzzhelper.profilesearch

import com.intellij.find.FindModel
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.xmlb.XmlSerializer
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.regex.PatternSyntaxException

class ProfileSearchTest : BasePlatformTestCase() {
    private val code = "package a\n\nfunc run() {\n    if ok {\n        call(a, b)\n        return x\n    }\n}\n"

    override fun setUp() {
        super.setUp()
        ProfileSearchSettingsState.getInstance().loadState(ProfileSearchSettingsState())
        myFixture.addFileToProject("pkg/user.go", code)
        myFixture.addFileToProject("pkg/user_test.go", code)
        myFixture.addFileToProject("mocks/user.go", code)
        myFixture.addFileToProject("docs/notes.txt", code)
    }

    private fun find(request: ProfileSearchRequest): List<ProfileSearchRow> {
        val rows = ConcurrentLinkedQueue<ProfileSearchRow>()
        ApplicationManager.getApplication().executeOnPooledThread {
            ProfileSearchRunner.search(project, request.toFindModel(project), EmptyProgressIndicator()) { rows.add(it) }
        }.get(30, TimeUnit.SECONDS)
        return rows.sortedBy { it.file.path }
    }

    private fun paths(request: ProfileSearchRequest) = find(request).map { it.file.path.removePrefix("/src/") }

    private fun profile(name: String) = ProfileSearchSettingsState.defaultProfiles().first { it.name == name }

    private val differentIndent = "      if ok {\n            call(a,b)\n  return x"

    fun testIgnoresIndentationWhenEnabled() {
        assertSize(4, find(ProfileSearchRequest(differentIndent, ignoreWhitespace = true)))
        assertEmpty(find(ProfileSearchRequest(differentIndent)))
    }

    fun testExactMultilineStillWorksWithoutOption() {
        assertSize(4, find(ProfileSearchRequest("if ok {\n        call(a, b)")))
    }

    fun testWhitespaceBetweenWordsIsRequired() {
        assertSize(4, find(ProfileSearchRequest("return   x", ignoreWhitespace = true)))
        assertEmpty(find(ProfileSearchRequest("returnx", ignoreWhitespace = true)))
        assertEmpty(find(ProfileSearchRequest("ret urn", ignoreWhitespace = true)))
    }

    fun testSpecialCharactersAreLiteral() {
        myFixture.addFileToProject("pkg/special.go", "x := a[0].b * (c + 1) // \\d \$1 ^é|\n")
        assertEquals(
            listOf("pkg/special.go"),
            paths(ProfileSearchRequest("a[0].b*(c+1) // \\d \$1 ^é|", ignoreWhitespace = true))
        )
    }

    fun testProfiles() {
        fun with(name: String) = paths(ProfileSearchRequest("call(", profile = profile(name)))
        assertEquals(listOf("mocks/user.go", "pkg/user.go", "pkg/user_test.go"), with("Go"))
        assertEquals(listOf("pkg/user.go"), with("Go (no tests/mocks)"))
        assertEquals(listOf("pkg/user_test.go"), with("Go tests"))
    }

    fun testCaseWordsAndRegex() {
        assertSize(4, find(ProfileSearchRequest("CALL", ignoreWhitespace = true)))
        assertEmpty(find(ProfileSearchRequest("CALL", ignoreWhitespace = true, matchCase = true)))
        assertSize(4, find(ProfileSearchRequest("cal", ignoreWhitespace = true)))
        assertEmpty(find(ProfileSearchRequest("cal", ignoreWhitespace = true, wholeWords = true)))
        assertSize(4, find(ProfileSearchRequest("call(a", ignoreWhitespace = true, wholeWords = true)))
        assertSize(4, find(ProfileSearchRequest("""c\w+\(a""", ignoreWhitespace = true, regex = true)))
    }

    fun testDirectoryIsCombinedWithProfile() {
        val pkg = myFixture.findFileInTempDir("pkg")
        val root = pkg.parent
        val go = profile("Go")
        assertEquals(
            listOf("pkg/user.go", "pkg/user_test.go"),
            paths(ProfileSearchRequest("call(", profile = go, area = SearchArea.InDirectory(pkg, true)))
        )
        assertEmpty(paths(ProfileSearchRequest("call(", profile = go, area = SearchArea.InDirectory(root, false))))
    }

    fun testContextFilter() {
        myFixture.addFileToProject("pkg/c.go", "package a\n\n// needle\nvar needle = \"needle\"\n")
        val rows = find(ProfileSearchRequest("needle", ignoreWhitespace = true, context = FindModel.SearchContext.IN_COMMENTS))
        assertEquals(listOf(2), rows.map { it.line })
    }

    fun testMatchesOnOneLineShareARow() {
        myFixture.addFileToProject("pkg/twice.go", "package a\n\nvar twice = twice + twice\n")
        val row = find(ProfileSearchRequest("twice")).single()
        assertSize(3, row.usages)
        assertEquals("var twice = twice + twice", row.chunks.joinToString("") { it.text }.trim())
    }

    fun testInvalidRegexIsReported() {
        assertThrows(PatternSyntaxException::class.java) { ProfileSearchRequest("(", regex = true).toFindModel(project) }
    }

    fun testSettingsRoundTrip() {
        fun reload(state: ProfileSearchSettingsState) = ProfileSearchSettingsState().apply {
            loadState(XmlSerializer.deserialize(XmlSerializer.serialize(state), ProfileSearchSettingsState::class.java))
        }.profiles

        val custom = mutableListOf(SearchProfile("mine", mutableListOf(PathFilter(PathFilterType.BLACKLIST, "x"))))
        assertEquals(custom, reload(ProfileSearchSettingsState().apply { profiles = custom }))
        assertEmpty(reload(ProfileSearchSettingsState().apply { profiles = mutableListOf() }))
        assertEquals(ProfileSearchSettingsState.defaultProfiles(), reload(ProfileSearchSettingsState()))
    }

    fun testCopyingAProfileIsIndependent() {
        val configurable = ProfileSearchConfigurable()
        configurable.createComponent()
        configurable.reset()
        assertFalse(configurable.isModified)
        configurable.list.selectedIndex = 1
        configurable.copySelected()
        assertEquals("Go (no tests/mocks) copy", configurable.nameField.text)
        configurable.nameField.text = "Go"
        assertThrows(ConfigurationException::class.java) { configurable.apply() } // duplicate name
        configurable.nameField.text = "short"
        configurable.list.selectedValue.filters.removeAt(3)
        configurable.apply()
        assertFalse(configurable.isModified)

        val saved = ProfileSearchSettingsState.getInstance().profiles
        assertEquals(listOf("Go", "Go (no tests/mocks)", "short", "Go tests"), saved.map { it.name })
        assertEquals(listOf(1, 4, 3, 1), saved.map { it.filters.size })
        configurable.disposeUIResources()
    }

    fun testPanelSearches() {
        val disposable = Disposer.newDisposable(testRootDisposable)
        ProfileSearchSettingsState.getInstance().selectedProfile = "Go"
        val panel = ProfileSearchPanel(project, disposable, null) {}
        panel.start(differentIndent, null)
        PlatformTestUtil.waitWithEventsDispatching("No results", { panel.results.itemsCount == 3 }, 20)
        Disposer.dispose(disposable)
    }
}
