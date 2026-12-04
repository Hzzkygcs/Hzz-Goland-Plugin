package com.hzz.tools.hzzhelper.stringnav

import com.intellij.util.xmlb.annotations.Tag

@Tag("navCondition")
class NavCondition {
    var fileGlob: String = ""
    var regex: String = ""

    fun copy(): NavCondition = NavCondition().also {
        it.fileGlob = fileGlob
        it.regex = regex
    }
}
