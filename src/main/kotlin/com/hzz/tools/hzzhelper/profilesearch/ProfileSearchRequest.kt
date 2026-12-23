package com.hzz.tools.hzzhelper.profilesearch

import com.hzz.tools.hzzhelper.stringnav.projectRelativePath
import com.intellij.find.FindModel
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.search.DelegatingGlobalSearchScope
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.GlobalSearchScopeUtil
import com.intellij.psi.search.GlobalSearchScopesCore
import com.intellij.psi.search.ProjectScope
import com.intellij.psi.search.SearchScope

sealed interface SearchArea {
    data object WholeProject : SearchArea
    data class InModule(val module: Module) : SearchArea
    data class InDirectory(val directory: VirtualFile, val recursive: Boolean) : SearchArea
    data class InScope(val scope: SearchScope) : SearchArea
}

/** Everything chosen in the dialog, translated to a [FindModel] so that the platform's own search does the work. */
data class ProfileSearchRequest(
    val query: String,
    val ignoreWhitespace: Boolean = false,
    val matchCase: Boolean = false,
    val wholeWords: Boolean = false,
    val regex: Boolean = false,
    val context: FindModel.SearchContext = FindModel.SearchContext.ANY,
    val profile: SearchProfile? = null,
    val area: SearchArea = SearchArea.WholeProject
) {
    /** A regex already controls its own whitespace, so the option only applies to plain text. */
    private val relaxWhitespace get() = ignoreWhitespace && !regex

    val isEmpty: Boolean get() = if (relaxWhitespace) query.isBlank() else query.isEmpty()

    /** @throws java.util.regex.PatternSyntaxException if the query or a profile filter is not a valid regex */
    fun toFindModel(project: Project): FindModel {
        if (regex) Regex(query)
        val request = this
        return FindModel().apply {
            isRegularExpressions = regex || relaxWhitespace
            stringToFind = if (relaxWhitespace) whitespaceInsensitiveRegex(query) else query
            isMultiline = relaxWhitespace || '\n' in query
            isCaseSensitive = matchCase
            isWholeWordsOnly = wholeWords
            searchContext = request.context
            isProjectScope = false
            isMultipleFiles = true
            isFindAll = true
            // Makes the platform walk this folder, which also covers folders that are not indexed.
            (area as? SearchArea.InDirectory)?.let {
                directoryName = it.directory.path
                isWithSubdirectories = it.recursive
            }
            isCustomScope = true
            customScope = scope(project)
            customScopeName = profile?.name ?: ALL_FILES
        }
    }

    private fun scope(project: Project): GlobalSearchScope {
        val base = when (area) {
            SearchArea.WholeProject -> ProjectScope.getContentScope(project)
            is SearchArea.InModule -> area.module.moduleContentScope
            is SearchArea.InDirectory ->
                GlobalSearchScopesCore.directoriesScope(project, area.recursive, area.directory)
            is SearchArea.InScope -> GlobalSearchScopeUtil.toGlobalSearchScope(area.scope, project)
        }
        return if (profile == null) base else ProfileScope(project, base, profile.deepCopy())
    }

    companion object {
        const val ALL_FILES = "All files"
    }
}

private class ProfileScope(private val project: Project, base: GlobalSearchScope, profile: SearchProfile) :
    DelegatingGlobalSearchScope(base, profile) {
    private val matcher = profile.compile()

    override fun contains(file: VirtualFile): Boolean =
        super.contains(file) && matcher.accepts(projectRelativePath(project, file))
}

/**
 * Regex matching [query] whatever its indentation, line breaks and spacing. Whitespace stays mandatory only where
 * it separates two words, so `return x` does not match `returnx` but `f(a,b)` matches `f(a, b)`.
 */
internal fun whitespaceInsensitiveRegex(query: String): String {
    fun isWord(c: Char) = c == '_' || c.isLetterOrDigit() || c.isSurrogate()

    val result = StringBuilder()
    var previous: Char? = null
    var gap = false
    for (c in query) {
        if (c.isWhitespace()) {
            gap = true
            continue
        }
        previous?.let {
            if (!isWord(it) || !isWord(c)) result.append("\\s*")
            else if (gap) result.append("\\s+")
        }
        if (c.code < 128 && !isWord(c)) result.append('\\')
        result.append(c)
        previous = c
        gap = false
    }
    return result.toString()
}
