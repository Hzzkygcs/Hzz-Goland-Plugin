@file:Suppress("UnstableApiUsage")

package com.hzz.tools.hzzhelper.stickylines

import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.editor.ex.EditorSettingsExternalizable
import com.intellij.openapi.editor.impl.EditorImpl
import com.intellij.openapi.editor.impl.stickyLines.VisualStickyLines
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.EditorTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.fixtures.impl.CodeInsightTestFixtureImpl

class GoStickyLinesTest : BasePlatformTestCase() {
    private lateinit var editor: EditorImpl

    private val tail = "\n".repeat(60) // leaves room to scroll
    private val body = (1..8).joinToString("\n") { "work($it)" }

    private val chain = """
        package a

        func run(a, b int) {
        for i := range 10 {
        if a > b {
        // in-if
        $body
        } else if a == b {
        // in-else-if
        $body
        } else {
        // in-else
        $body
        }
        }
        }
        $tail
    """.trimIndent().lines().joinToString("\n") { it.trim() }

    override fun setUp() {
        super.setUp()
        EditorSettingsExternalizable.getInstance().setStickyLinesShown(true)
    }

    fun testIfBodyShowsOnlyIf() {
        assertEquals(listOf("func run(a, b int) {", "for i := range 10 {", "if a > b {"), pinnedAt(chain, "// in-if"))
    }

    fun testElseIfShowsIfAndCurrentBranch() {
        assertEquals(
            listOf("func run(a, b int) {", "for i := range 10 {", "if a > b {", "} else if a == b {"),
            pinnedAt(chain, "// in-else-if"),
        )
    }

    fun testElseShowsOnlyNegatedConditions() {
        assertEquals(
            listOf("func run(a, b int) {", "for i := range 10 {", "NOT (a > b) && NOT (a == b)"),
            pinnedAt(chain, "// in-else"),
        )
    }

    fun testMediumPriorityIsEvictedFirstAndGapIsMarked() {
        assertEquals(
            listOf("func run(a, b int) {", "for i := range 10 {", "=} else if a == b {"),
            pinnedAt(chain, "// in-else-if", limit = 3),
        )
    }

    fun testFunctionSurvivesDeepNesting() {
        val conditions = (1..7).joinToString("\n") { "if a > $it {" }
        val text = "package a\n\nfunc run(a int) {\n$conditions\n// deep\n$body\n${"}\n".repeat(8)}$tail"
        assertEquals(
            listOf("func run(a int) {", "=if a > 4 {", "if a > 5 {", "if a > 6 {", "if a > 7 {"),
            pinnedAt(text, "// deep"),
        )
    }

    fun testOutermostIsEvictedFirstAmongMediumPriority() {
        val text = "package a\n\nfunc run(a, b int) {\nswitch a {\ncase 1:\nswitch b {\ncase 2:\n// deep\n$body\n}\n}\n}\n$tail"
        assertEquals(
            listOf("func run(a, b int) {", "=case 1:", "switch b {", "case 2:"),
            pinnedAt(text, "// deep", limit = 4),
        )
    }

    fun testSwitchAndSelect() {
        for ((header, clause) in listOf(
            "switch a {" to "case 1:",
            "switch {" to "case a > 1:",
            "switch x := a; x {" to "default:",
            "switch v := any(a).(type) {" to "case int:",
            "select {" to "case <-ch:",
        )) {
            val text = "package a\n\nfunc run(a int, ch chan int) {\n$header\n$clause\n// here\n$body\n}\n}\n$tail"
            assertEquals(listOf("func run(a int, ch chan int) {", header, clause), pinnedAt(text, "// here"))
        }
    }

    /** Text of pinned lines; "=" marks a hidden gap above the line. */
    private fun pinnedAt(text: String, marker: String, limit: Int = 5): List<String> {
        EditorSettingsExternalizable.getInstance().setStickyLineLimit(limit)
        val file = myFixture.configureByText("a.go", text)
        // the fixture's own editor has no sticky panel because it isn't a MAIN_EDITOR
        editor = EditorFactory.getInstance()
            .createEditor(file.fileDocument, project, file.virtualFile, false, EditorKind.MAIN_EDITOR) as EditorImpl
        val created = editor
        Disposer.register(testRootDisposable) { EditorFactory.getInstance().releaseEditor(created) }
        EditorTestUtil.setEditorVisibleSize(editor, 80, 30)
        CodeInsightTestFixtureImpl.instantiateAndRun(file, editor, intArrayOf(), false)
        val model = checkNotNull(GoStickyLinesModel.get(editor)) { "not installed" }

        val markerOffset = text.lines().indexOfFirst { it == marker }
        editor.scrollingModel.disableAnimation()
        editor.scrollingModel.scrollVertically(editor.visualLineToY(markerOffset) + 1)

        val manager = read(editor, "myStickyLinesManager")
        val lines = (read(manager, "visualStickyLines") as VisualStickyLines).lines(editor.scrollingModel.visibleArea)
        return lines.map {
            val decoration = model.decorations[it.primaryLine()]
            val shown = decoration?.replacementText ?: text.lines()[it.primaryLine()]
            if (decoration?.gapAbove == true) "=$shown" else shown
        }
    }

    private fun read(owner: Any, name: String): Any =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)
}
