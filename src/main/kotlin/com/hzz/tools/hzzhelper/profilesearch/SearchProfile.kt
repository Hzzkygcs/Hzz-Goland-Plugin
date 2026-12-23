package com.hzz.tools.hzzhelper.profilesearch

import com.intellij.util.xmlb.annotations.Tag
import com.intellij.util.xmlb.annotations.XCollection

enum class PathFilterType(private val label: String) {
    WHITELIST("Whitelist"),
    BLACKLIST("Blacklist");

    override fun toString(): String = label
}

@Tag("filter")
data class PathFilter(
    var type: PathFilterType = PathFilterType.WHITELIST,
    var regex: String = ""
)

/** A named set of path filters. Paths are matched from the project root with a leading slash, e.g. `/pkg/a.go`. */
@Tag("profile")
data class SearchProfile(
    var name: String = "",
    @get:XCollection(propertyElementName = "filters")
    var filters: MutableList<PathFilter> = mutableListOf()
) {
    fun deepCopy(newName: String = name): SearchProfile =
        SearchProfile(newName, filters.mapTo(mutableListOf()) { it.copy() })

    /** @throws java.util.regex.PatternSyntaxException if one of the filters is not a valid regex */
    fun compile(): PathMatcher {
        val (whitelist, blacklist) = filters.filter { it.regex.isNotBlank() }
            .partition { it.type == PathFilterType.WHITELIST }
        return PathMatcher(whitelist.map { Regex(it.regex) }, blacklist.map { Regex(it.regex) })
    }
}

/** Accepts paths matching any whitelist regex (or every path when there is none) and no blacklist regex. */
class PathMatcher(private val whitelist: List<Regex>, private val blacklist: List<Regex>) {
    fun accepts(path: String): Boolean =
        (whitelist.isEmpty() || whitelist.any { it.containsMatchIn(path) }) &&
            blacklist.none { it.containsMatchIn(path) }
}
