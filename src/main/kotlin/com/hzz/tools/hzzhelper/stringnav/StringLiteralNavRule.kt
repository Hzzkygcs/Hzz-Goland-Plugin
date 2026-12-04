package com.hzz.tools.hzzhelper.stringnav

import com.intellij.util.xmlb.annotations.Tag

@Tag("rule")
class StringLiteralNavRule {
    var name: String = "New Rule"
    var enabled: Boolean = true
    var viceVersa: Boolean = false

    @Tag("source")
    var sourceCondition: NavCondition = NavCondition()

    @Tag("target")
    var targetCondition: NavCondition = NavCondition()
}
