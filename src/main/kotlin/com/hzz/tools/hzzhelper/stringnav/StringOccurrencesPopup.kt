package com.hzz.tools.hzzhelper.stringnav

import com.goide.GoFileType
import com.goide.psi.GoStringLiteral
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.Disposer
import com.intellij.ui.CollectionListModel
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.ListUtil
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.TreeUIHelper
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.concurrency.AppExecutorUtil
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.ListSelectionModel

/** Lists occurrences of a literal. The checkboxes start from the settings and only affect this popup. */
class StringOccurrencesPopup(
    private val literal: GoStringLiteral,
    options: StringMatchOptions,
    initial: List<StringOccurrence>
) : Disposable {
    private val project = literal.project
    private val model = CollectionListModel<StringOccurrence>()
    private var popup: JBPopup? = null

    val exactMatch = JBCheckBox("Exact match", options.mode == StringMatchMode.EXACT)
    val matchCase = JBCheckBox("Match case", options.matchCase)
    val occurrences: List<StringOccurrence> get() = model.items

    private val list = JBList(model)

    init {
        list.selectionMode = ListSelectionModel.SINGLE_SELECTION
        list.cellRenderer = OccurrenceRenderer()
        ListUtil.installAutoSelectOnMouseMove(list)
        TreeUIHelper.getInstance().installListSpeedSearch(list) { "${it.lineText} ${it.location}" }
        list.registerKeyboardAction(
            { openSelected() }, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_FOCUSED
        )
        list.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                val index = list.locationToIndex(e.point)
                if (e.button != MouseEvent.BUTTON1 || index < 0 || !list.getCellBounds(index, index).contains(e.point)) return
                list.selectedIndex = index
                openSelected()
            }
        })
        exactMatch.mnemonic = KeyEvent.VK_E
        matchCase.mnemonic = KeyEvent.VK_C
        for (checkBox in listOf(exactMatch, matchCase)) {
            checkBox.isFocusable = false // keeps arrows, Enter and speed search working in the list
            checkBox.addActionListener { refresh() }
        }
        setOccurrences(initial)
    }

    fun show(editor: Editor) {
        val toggles = JPanel(FlowLayout(FlowLayout.LEFT, 8, 2))
        toggles.add(exactMatch)
        toggles.add(matchCase)
        val panel = JPanel(BorderLayout())
        panel.add(toggles, BorderLayout.NORTH)
        panel.add(JBScrollPane(list), BorderLayout.CENTER)

        val popup = JBPopupFactory.getInstance().createComponentPopupBuilder(panel, list)
            .setTitle("String Literal Occurrences")
            .setRequestFocus(true)
            .setMovable(true)
            .setResizable(true)
            .createPopup()
        Disposer.register(popup, this)
        this.popup = popup
        popup.showInBestPositionFor(editor)
    }

    private fun refresh() {
        val options = StringMatchOptions(
            if (exactMatch.isSelected) StringMatchMode.EXACT else StringMatchMode.CONTAINS, matchCase.isSelected
        )
        list.setPaintBusy(true)
        ReadAction.nonBlocking<List<StringOccurrence>> { StringOccurrenceSearch.find(literal, options) }
            .expireWith(this)
            .coalesceBy(this) // a newer toggle cancels the running search
            .finishOnUiThread(ModalityState.any()) {
                list.setPaintBusy(false)
                setOccurrences(it)
                popup?.pack(true, true)
            }
            .submit(AppExecutorUtil.getAppExecutorService())
    }

    private fun setOccurrences(found: List<StringOccurrence>) {
        model.replaceAll(found)
        list.emptyText.text = "No other matching string literals"
        list.visibleRowCount = found.size.coerceIn(MIN_ROWS, MAX_ROWS)
        if (found.isNotEmpty()) list.selectedIndex = 0
    }

    private fun openSelected() {
        val selected = list.selectedValue ?: return
        popup?.closeOk(null)
        selected.navigate(project)
    }

    override fun dispose() = Unit

    private class OccurrenceRenderer : ColoredListCellRenderer<StringOccurrence>() {
        override fun customizeCellRenderer(
            list: JList<out StringOccurrence>, value: StringOccurrence, index: Int, selected: Boolean, hasFocus: Boolean
        ) {
            icon = GoFileType.INSTANCE.icon
            append(value.lineText)
            append("  ${value.location}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
        }
    }

    private companion object {
        const val MIN_ROWS = 3
        const val MAX_ROWS = 15
    }
}
