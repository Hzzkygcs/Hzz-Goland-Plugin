package com.hzz.tools.hzzhelper.stringnav

import com.goide.psi.GoStringLiteral
import com.hzz.tools.hzzhelper.settings.SmartGoToSettingsState
import com.intellij.codeInsight.navigation.actions.GotoDeclarationAction
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.xmlb.XmlSerializer

class StringOccurrenceNavTest : BasePlatformTestCase() {
    private val navSettings get() = StringLiteralNavSettingsState.getInstance()
    private val goToSettings get() = SmartGoToSettingsState.getInstance()

    override fun tearDown() {
        try {
            navSettings.matchMode = StringMatchMode.EXACT
            navSettings.matchCase = true
            navSettings.rules = mutableListOf()
            goToSettings.implementationBlacklistRegex = "mock"
        } finally {
            super.tearDown()
        }
    }

    fun testExactModeFindsOnlyEqualLiterals() {
        addOthers()
        assertEquals(listOf("b.go:3", "c.go:3"), clickOn("\"user<caret>_id\""))
    }

    fun testContainsModeFindsLongerLiterals() {
        addOthers()
        navSettings.matchMode = StringMatchMode.CONTAINS
        assertEquals(listOf("b.go:3", "b.go:4", "c.go:3"), clickOn("\"user<caret>_id\""))
    }

    fun testBlacklistExcludesMocksAndTests() {
        addOthers()
        myFixture.addFileToProject("mocks/d.go", "package mocks\n\nvar d = \"user_id\"\n")
        myFixture.addFileToProject("b_test.go", "package a\n\nvar t = \"user_id\"\n")
        goToSettings.implementationBlacklistRegex = "/mocks/|_test\\.go$"
        assertEquals(listOf("b.go:3", "c.go:3"), clickOn("\"user<caret>_id\""))
        goToSettings.implementationBlacklistRegex = ""
        assertEquals(4, clickOn("\"user<caret>_id\"").size)
    }

    fun testShortAndEscapedLiterals() {
        myFixture.addFileToProject("b.go", "package a\n\nvar b = \"id\"\nvar c = \"say \\\"hello\\\"\\n\"\n")
        assertEquals(listOf("b.go:3"), clickOn("\"i<caret>d\""))
        assertEquals(listOf("b.go:4"), clickOn("\"say \\\"hel<caret>lo\\\"\\n\""))
    }

    fun testCatchAllRuleFallsBackToOccurrences() {
        addOthers()
        myFixture.addFileToProject("big.go", "package a\n" + "// filler\n".repeat(2000))
        addRule(".*")
        assertEquals(listOf("b.go:3", "c.go:3"), clickOn("\"user<caret>_id\""))
    }

    fun testSpecificRuleStillWins() {
        addOthers()
        myFixture.addFileToProject("rule.go", "package a\n\nfunc ruleTarget() {}\n")
        addRule("ruleTarget")
        myFixture.configureByText("a.go", "package a\n\nvar a = \"user<caret>_id\"\n")
        assertEquals(listOf("ruleTarget"), declarations().map { it.text })
    }

    fun testBlacklistAppliesToRuleTargets() {
        myFixture.addFileToProject("mocks/rule.go", "package mocks\n\nfunc ruleTarget() {}\n")
        myFixture.addFileToProject("rule.go", "package a\n\nfunc ruleTarget() {}\n")
        addRule("ruleTarget")
        myFixture.configureByText("a.go", "package a\n\nvar a = \"user<caret>_id\"\n")
        assertEquals(listOf("rule.go"), declarations().map { it.containingFile.name })
    }

    fun testImportKeepsNativeNavigation() {
        myFixture.addFileToProject("b.go", "package a\n\nvar b = \"fmt\"\n")
        myFixture.configureByText("a.go", "package a\n\nimport \"f<caret>mt\"\n")
        assertFalse(declarations().any { it is StringOccurrencesTarget })
    }

    fun testSingleOccurrenceIsOpenedDirectly() {
        val other = myFixture.addFileToProject("b.go", "package a\n\nvar b = \"user_id\"\n")
        myFixture.configureByText("a.go", "package a\n\nvar a = \"user<caret>_id\"\n")
        myFixture.performEditorAction(IdeActions.ACTION_GOTO_DECLARATION)
        val editor = FileEditorManager.getInstance(project).selectedTextEditor!!
        assertEquals(other.virtualFile, editor.virtualFile)
        assertEquals(other.text.indexOf("\"user_id\""), editor.caretModel.offset)
    }

    fun testOccurrenceShowsSourceLine() {
        addOthers()
        clickOn("\"user<caret>_id\"")
        assertEquals("var b = \"user_id\"", search().first().lineText)
    }

    fun testMatchCaseOption() {
        myFixture.addFileToProject("b.go", "package a\n\nvar b = \"USER_ID\"\nvar c = \"My User_Id\"\n")
        assertEmpty(clickOn("\"user<caret>_id\""))
        navSettings.matchCase = false
        assertEquals(listOf("b.go:3"), clickOn("\"user<caret>_id\""))
        navSettings.matchMode = StringMatchMode.CONTAINS
        assertEquals(listOf("b.go:3", "b.go:4"), clickOn("\"user<caret>_id\""))
    }

    fun testPopupTogglesRefreshListWithoutChangingSettings() {
        addOthers()
        myFixture.addFileToProject("d.go", "package a\n\nvar d = \"USER_ID\"\n")
        clickOn("\"user<caret>_id\"")
        val popup = StringOccurrencesPopup(literalAtCaret()!!, navSettings.matchOptions, search())
        Disposer.register(testRootDisposable, popup)
        assertEquals(2, popup.occurrences.size)
        popup.exactMatch.doClick()
        PlatformTestUtil.waitWithEventsDispatching("substring", { popup.occurrences.size == 3 }, 10)
        popup.matchCase.doClick()
        PlatformTestUtil.waitWithEventsDispatching("ignore case", { popup.occurrences.size == 4 }, 10)
        popup.exactMatch.doClick()
        PlatformTestUtil.waitWithEventsDispatching("exact, ignore case", { popup.occurrences.size == 3 }, 10)
        assertEquals(StringMatchOptions(StringMatchMode.EXACT, true), navSettings.matchOptions)
    }

    fun testMatchModeIsPersisted() {
        navSettings.matchMode = StringMatchMode.CONTAINS
        val restored = XmlSerializer.deserialize(
            XmlSerializer.serialize(navSettings), StringLiteralNavSettingsState::class.java
        )
        assertEquals(StringMatchMode.CONTAINS, restored.matchMode)
    }

    private fun addRule(targetRegex: String) {
        navSettings.rules = mutableListOf(StringLiteralNavRule().apply {
            sourceCondition.regex = ".*"
            targetCondition.regex = targetRegex
        })
    }

    private fun addOthers() {
        myFixture.addFileToProject("b.go", "package a\n\nvar b = \"user_id\"\nvar b2 = \"the user_id column\"\n// user_id\n")
        myFixture.addFileToProject("c.go", "package a\n\nvar c = `user_id`\n")
    }

    private fun clickOn(literal: String): List<String> {
        myFixture.configureByText("a.go", "package a\n\nvar a = $literal\n")
        assertInstanceOf(declarations().single(), StringOccurrencesTarget::class.java)
        return search().map { it.location.substringAfterLast('/') }
    }

    private fun declarations(): List<PsiElement> =
        GotoDeclarationAction.findAllTargetElements(project, myFixture.editor, myFixture.caretOffset).toList()

    private fun literalAtCaret(): GoStringLiteral? =
        PsiTreeUtil.getParentOfType(myFixture.file.findElementAt(myFixture.caretOffset), GoStringLiteral::class.java, false)

    private fun search(): List<StringOccurrence> =
        StringOccurrenceSearch.find(literalAtCaret()!!, navSettings.matchOptions)
}
