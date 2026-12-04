package com.hzz.tools.hzzhelper.stringnav

import com.goide.GoFileType
import com.goide.psi.GoImportSpec
import com.goide.psi.GoStringLiteral
import com.hzz.tools.hzzhelper.settings.SmartGoToSettingsState
import com.intellij.find.ngrams.TrigramIndex
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.util.text.TrigramBuilder
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiManager
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.indexing.FileBasedIndex
import java.util.regex.PatternSyntaxException

/** Finds other Go string literals matching a clicked one. Import paths are never searched from or returned. */
object StringOccurrenceSearch {

    fun find(clicked: GoStringLiteral, options: StringMatchOptions): List<StringOccurrence> {
        if (!clicked.isValid) return emptyList()
        val project = clicked.project
        val value = clicked.decodedText
        if (!isSearchable(clicked) || DumbService.isDumb(project)) return emptyList()

        // Escaped characters differ between source and value, so look for the longest part spelled the same in both.
        val needle = needleOf(value)
        val blacklist = fileBlacklist()

        val psiManager = PsiManager.getInstance(project)
        val results = mutableListOf<StringOccurrence>()
        for (vFile in candidateFiles(project, needle).sortedBy { it.path }) {
            ProgressManager.checkCanceled()
            if (blacklist != null && blacklist.containsMatchIn(projectRelativePath(project, vFile))) continue
            val psiFile = psiManager.findFile(vFile) ?: continue
            val text = psiFile.viewProvider.contents.toString()

            var offset = text.indexOf(needle, ignoreCase = !options.matchCase)
            while (offset >= 0) {
                val literal = PsiTreeUtil.getParentOfType(
                    psiFile.findElementAt(offset), GoStringLiteral::class.java, false
                )
                if (literal != null && literal != clicked && literal.parent !is GoImportSpec &&
                    options.matches(literal.decodedText, value)
                ) {
                    results += occurrence(project, vFile, text, literal.textOffset)
                }
                // Continue after the whole literal so it is reported once.
                offset = text.indexOf(
                    needle, literal?.textRange?.endOffset ?: (offset + needle.length), ignoreCase = !options.matchCase
                )
            }
        }
        return results
    }

    fun isSearchable(literal: GoStringLiteral): Boolean =
        literal.parent !is GoImportSpec && needleOf(literal.decodedText).isNotBlank()

    private fun needleOf(value: String): String = value.split(ESCAPABLE).maxBy { it.length }

    private fun occurrence(project: Project, file: VirtualFile, text: String, offset: Int): StringOccurrence {
        val start = text.lastIndexOf('\n', offset) + 1
        val end = text.indexOf('\n', offset).let { if (it < 0) text.length else it }
        val line = StringUtil.countNewLines(text.subSequence(0, offset)) + 1
        val path = projectRelativePath(project, file).removePrefix("/")
        return StringOccurrence(file, offset, text.substring(start, end).trim().take(MAX_LINE_LENGTH), "$path:$line")
    }

    /** The trigram index ignores case, so it serves both case modes. */
    private fun candidateFiles(project: Project, needle: String): Collection<VirtualFile> {
        val goFiles = GlobalSearchScope.getScopeRestrictedByFileTypes(
            GlobalSearchScope.projectScope(project), GoFileType.INSTANCE
        )
        val trigrams = TrigramBuilder.getTrigrams(needle)
        if (trigrams.isEmpty() || !TrigramIndex.isEnabled()) {
            return FileTypeIndex.getFiles(GoFileType.INSTANCE, goFiles)
        }
        val files = mutableListOf<VirtualFile>()
        FileBasedIndex.getInstance().getFilesWithKey(TrigramIndex.INDEX_ID, trigrams, { files.add(it) }, goFiles)
        return files
    }

    private const val MAX_LINE_LENGTH = 120
    private val ESCAPABLE = Regex("""[\\"'\p{Cntrl}]""")
}

/** The blacklist shared with interface navigation, or null when it is blank or invalid. */
internal fun fileBlacklist(): Regex? {
    val pattern = SmartGoToSettingsState.getInstance().implementationBlacklistRegex
    if (pattern.isBlank()) return null
    return try {
        Regex(pattern)
    } catch (_: PatternSyntaxException) {
        null
    }
}

/** Path from the project root with a leading slash, so a pattern like `/mocks/` also matches a top-level folder. */
internal fun projectRelativePath(project: Project, file: VirtualFile): String =
    "/" + file.path.removePrefix(project.basePath.orEmpty()).removePrefix("/")
