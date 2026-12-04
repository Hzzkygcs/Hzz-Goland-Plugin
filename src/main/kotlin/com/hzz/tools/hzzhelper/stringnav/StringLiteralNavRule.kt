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

    fun copy(): StringLiteralNavRule = StringLiteralNavRule().also {
        it.name = name
        it.enabled = enabled
        it.viceVersa = viceVersa
        it.sourceCondition = sourceCondition.copy()
        it.targetCondition = targetCondition.copy()
    }
}
