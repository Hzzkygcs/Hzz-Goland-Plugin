package com.hzz.tools.hzzhelper.stringnav

enum class StringMatchMode(private val label: String) {
    EXACT("Exact match"),
    CONTAINS("Contains the clicked string");

    override fun toString(): String = label
}

data class StringMatchOptions(val mode: StringMatchMode, val matchCase: Boolean) {
    fun matches(candidate: String, clicked: String): Boolean = when (mode) {
        StringMatchMode.EXACT -> candidate.equals(clicked, ignoreCase = !matchCase)
        StringMatchMode.CONTAINS -> candidate.contains(clicked, ignoreCase = !matchCase)
    }
}
