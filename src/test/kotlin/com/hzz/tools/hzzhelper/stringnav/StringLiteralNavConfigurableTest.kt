package com.hzz.tools.hzzhelper.stringnav

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.UIUtil
import com.intellij.util.xmlb.XmlSerializer
import javax.swing.JComponent

class StringLiteralNavConfigurableTest : BasePlatformTestCase() {
    private val settings get() = StringLiteralNavSettingsState.getInstance()

    override fun setUp() {
        super.setUp()
        settings.rules = mutableListOf(rule("first", "a.*"), rule("second", "b.*"))
    }

    override fun tearDown() {
        try {
            settings.rules = mutableListOf()
        } finally {
            super.tearDown()
        }
    }

    fun testReopenedPageShowsSavedRule() {
        val (_, page) = open()
        assertTrue(texts(page).containsAll(listOf("first", "a.*")))
    }

    fun testSelectingRulesKeepsTheirValues() {
        val (configurable, page) = open()
        val list = UIUtil.findComponentOfType(page, JBList::class.java)!!
        list.selectedIndex = 1
        assertTrue(texts(page).containsAll(listOf("second", "b.*")))
        list.clearSelection()
        list.selectedIndex = 0
        configurable.apply()
        assertEquals(listOf("first" to "a.*", "second" to "b.*"), saved())
    }

    fun testEditIsSavedToTheEditedRule() {
        val (configurable, page) = open()
        UIUtil.findComponentsOfType(page, JBTextField::class.java).first { it.text == "a.*" }.text = "edited"
        assertTrue(configurable.isModified)
        UIUtil.findComponentOfType(page, JBList::class.java)!!.selectedIndex = 1
        configurable.apply()
        assertEquals(listOf("first" to "edited", "second" to "b.*"), saved())
        assertTrue(texts(open().second).contains("edited"))
    }

    fun testRulesSurviveSerialization() {
        val restored = StringLiteralNavSettingsState()
        restored.loadState(
            XmlSerializer.deserialize(XmlSerializer.serialize(settings), StringLiteralNavSettingsState::class.java)
        )
        assertEquals(saved(), restored.rules.map { it.name to it.targetCondition.regex })
    }

    private fun open(): Pair<StringLiteralNavConfigurable, JComponent> {
        val configurable = StringLiteralNavConfigurable()
        val page = configurable.createComponent()
        configurable.reset()
        return configurable to page
    }

    private fun texts(page: JComponent) = UIUtil.findComponentsOfType(page, JBTextField::class.java).map { it.text }

    private fun saved() = settings.rules.map { it.name to it.targetCondition.regex }

    private fun rule(name: String, regex: String) = StringLiteralNavRule().also {
        it.name = name
        it.targetCondition.regex = regex
    }
}
