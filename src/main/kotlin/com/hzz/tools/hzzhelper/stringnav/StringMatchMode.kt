package com.hzz.tools.hzzhelper.stringnav

enum class StringMatchMode(private val label: String) {
    EXACT("Exact match"),
    CONTAINS("Contains the clicked string");

    fun matches(candidate: String, clicked: String): Boolean = when (this) {
        EXACT -> candidate == clicked
        CONTAINS -> candidate.contains(clicked)
    }

    override fun toString(): String = label
}
