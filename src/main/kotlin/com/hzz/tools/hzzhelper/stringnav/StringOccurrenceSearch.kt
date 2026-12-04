package com.hzz.tools.hzzhelper.stringnav

import com.goide.GoFileType
import com.goide.psi.GoImportSpec
import com.goide.psi.GoStringLiteral
import com.intellij.find.ngrams.TrigramIndex
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.TrigramBuilder
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiManager
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.indexing.FileBasedIndex

/** Finds other Go string literals matching a clicked one. Import paths are never searched from or returned. */
object StringOccurrenceSearch {

    fun find(clicked: GoStringLiteral, mode: StringMatchMode, blacklist: Regex?): List<GoStringLiteral> {
        val project = clicked.project
        val value = clicked.decodedText
        if (value.isBlank() || clicked.parent is GoImportSpec || DumbService.isDumb(project)) return emptyList()

        // Escaped characters differ between source and value, so look for the longest part spelled the same in both.
        val needle = value.split(ESCAPABLE).maxBy { it.length }
        if (needle.isEmpty()) return emptyList()

        val psiManager = PsiManager.getInstance(project)
        val results = mutableListOf<GoStringLiteral>()
        for (vFile in candidateFiles(project, needle).sortedBy { it.path }) {
            ProgressManager.checkCanceled()
            if (blacklist != null && blacklist.containsMatchIn(projectRelativePath(project, vFile))) continue
            val psiFile = psiManager.findFile(vFile) ?: continue
            val text = psiFile.viewProvider.contents

            var offset = text.indexOf(needle)
            while (offset >= 0) {
                val literal = PsiTreeUtil.getParentOfType(
                    psiFile.findElementAt(offset), GoStringLiteral::class.java, false
                )
                if (literal != null && literal != clicked && literal.parent !is GoImportSpec &&
                    mode.matches(literal.decodedText, value)
                ) {
                    results += literal
                }
                // Continue after the whole literal so it is reported once.
                offset = text.indexOf(needle, literal?.textRange?.endOffset ?: (offset + needle.length))
            }
        }
        return results
    }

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

    private val ESCAPABLE = Regex("""[\\"'\p{Cntrl}]""")
}

/** Path from the project root with a leading slash, so a pattern like `/mocks/` also matches a top-level folder. */
internal fun projectRelativePath(project: Project, file: VirtualFile): String =
    "/" + file.path.removePrefix(project.basePath.orEmpty()).removePrefix("/")
