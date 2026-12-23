package com.hzz.tools.hzzhelper.profilesearch

import com.intellij.find.FindModel
import com.intellij.find.impl.FindInProjectUtil
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.usageView.UsageInfo
import com.intellij.usages.TextChunk
import com.intellij.usages.UsageInfo2UsageAdapter
import com.intellij.usages.UsageSearcher
import com.intellij.usages.UsageTarget
import com.intellij.usages.UsageViewManager
import com.intellij.usages.UsageViewPresentation
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** One line of the result list. [usages] holds every match starting on that line. */
class ProfileSearchRow(
    val file: VirtualFile,
    val line: Int,
    val chunks: List<TextChunk>,
    val usages: MutableList<UsageInfo>
)

data class ProfileSearchSummary(val matches: Int, val files: Int, val limited: Boolean)

object ProfileSearchRunner {
    const val MAX_MATCHES = 500

    /** Searches on the calling background thread. [onRow] may be called from several threads. */
    fun search(
        project: Project, model: FindModel, indicator: ProgressIndicator, onRow: (ProfileSearchRow) -> Unit
    ): ProfileSearchSummary {
        val rows = ConcurrentHashMap<Pair<VirtualFile, Int>, ProfileSearchRow>()
        val files = ConcurrentHashMap.newKeySet<VirtualFile>()
        val matches = AtomicInteger()
        val processPresentation = FindInProjectUtil.setupProcessPresentation(true, UsageViewPresentation())
        FindInProjectUtil.findUsages(model, project, indicator, processPresentation, emptySet<VirtualFile>()) { usage ->
            if (indicator.isCanceled || matches.get() >= MAX_MATCHES) return@findUsages false
            ReadAction.run<RuntimeException> {
                val file = usage.virtualFile ?: return@run
                if (matches.incrementAndGet() > MAX_MATCHES) return@run
                files.add(file)
                val adapter = UsageInfo2UsageAdapter(usage)
                var created = false
                val row = rows.computeIfAbsent(file to adapter.line) {
                    created = true
                    adapter.updateCachedPresentation() // otherwise filled in lazily and still empty here
                    // The first chunk is the line number, which the list shows on the right instead.
                    ProfileSearchRow(file, adapter.line, adapter.presentation.text.drop(1), CopyOnWriteArrayList(listOf(usage)))
                }
                if (created) onRow(row) else row.usages.add(usage)
            }
            true
        }
        val count = matches.get()
        return ProfileSearchSummary(minOf(count, MAX_MATCHES), files.size, count >= MAX_MATCHES)
    }

    fun openInFindWindow(project: Project, request: ProfileSearchRequest, newTab: Boolean) {
        val model = request.toFindModel(project)
        val profileName = request.profile?.name ?: ProfileSearchRequest.ALL_FILES
        val query = request.query.trim().lineSequence().first().take(60)
        val presentation = FindInProjectUtil.setupViewPresentation(newTab, model).apply {
            // The defaults would show the generated regex.
            searchString = query
            tabText = "'$query' in $profileName"
            toolwindowTitle = "Occurrences of '$query' in $profileName"
            scopeText = profileName
        }
        val processPresentation = FindInProjectUtil.setupProcessPresentation(true, presentation)
        val target = object : FindInProjectUtil.StringUsageTarget(project, model) {
            override fun getPresentableText(): String = presentation.toolwindowTitle
            override fun showSettings() = ProfileSearchDialog.show(project, request.query, request.area)
            override fun findUsages() = openInFindWindow(project, request, newTab)
        }
        UsageViewManager.getInstance(project).searchAndShowUsages(
            arrayOf<UsageTarget>(target),
            {
                UsageSearcher { processor ->
                    FindInProjectUtil.findUsages(model.clone(), project, { info: UsageInfo ->
                        val usage = ReadAction.compute<UsageInfo2UsageAdapter, RuntimeException> { UsageInfo2UsageAdapter(info) }
                        processor.process(usage)
                    }, processPresentation)
                }
            },
            processPresentation, presentation, null
        )
    }
}
