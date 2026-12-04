package com.hzz.tools.hzzhelper.stringnav

import com.hzz.tools.hzzhelper.settings.SmartGoToSettingsState
import com.intellij.codeInsight.navigation.actions.GotoDeclarationAction
import com.intellij.codeInsight.navigation.targetPresentation
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.psi.PsiElement
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.xmlb.XmlSerializer

class StringOccurrenceNavTest : BasePlatformTestCase() {
    private val navSettings get() = StringLiteralNavSettingsState.getInstance()
    private val goToSettings get() = SmartGoToSettingsState.getInstance()

    override fun tearDown() {
        try {
            navSettings.matchMode = StringMatchMode.EXACT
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
        assertEmpty(clickOn("\"user<caret>_id\""))
        val found = GotoDeclarationAction.findAllTargetElements(project, myFixture.editor, myFixture.caretOffset)
        assertEquals(listOf("ruleTarget"), found.map { it.text })
    }

    fun testImportKeepsNativeNavigation() {
        myFixture.addFileToProject("b.go", "package a\n\nvar b = \"fmt\"\n")
        myFixture.configureByText("a.go", "package a\n\nimport \"f<caret>mt\"\n")
        assertEmpty(targets())
    }

    fun testSingleOccurrenceIsOpenedDirectly() {
        val other = myFixture.addFileToProject("b.go", "package a\n\nvar b = \"user_id\"\n")
        myFixture.configureByText("a.go", "package a\n\nvar a = \"user<caret>_id\"\n")
        myFixture.performEditorAction(IdeActions.ACTION_GOTO_DECLARATION)
        val editor = FileEditorManager.getInstance(project).selectedTextEditor!!
        assertEquals(other.virtualFile, editor.virtualFile)
        assertEquals(other.text.indexOf("\"user_id\""), editor.caretModel.offset)
    }

    fun testPopupShowsSourceLineAndLocation() {
        addOthers()
        clickOn("\"user<caret>_id\"")
        val presentation = targetPresentation(targets().first() as PsiElement)
        assertEquals("var b = \"user_id\"", presentation.presentableText)
        assertTrue(presentation.containerText, presentation.containerText.orEmpty().contains("b.go:3"))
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
        return targets().map { it.locationString.substringAfterLast('/') }
    }

    private fun targets(): List<StringOccurrenceTarget> =
        GotoDeclarationAction.findAllTargetElements(project, myFixture.editor, myFixture.caretOffset)
            .filterIsInstance<StringOccurrenceTarget>()
}
