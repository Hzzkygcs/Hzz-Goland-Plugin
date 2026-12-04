package com.hzz.tools.hzzhelper.stringnav

import com.goide.psi.GoStringLiteral
import com.hzz.tools.hzzhelper.settings.SmartGoToSettingsState
import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiPolyVariantReference
import com.intellij.psi.util.PsiTreeUtil
import java.nio.file.FileSystems
import java.nio.file.Paths
import java.util.regex.PatternSyntaxException

class StringLiteralNavHandler : GotoDeclarationHandler {

    override fun getGotoDeclarationTargets(
        sourceElement: PsiElement?,
        offset: Int,
        editor: Editor
    ): Array<PsiElement>? {
        sourceElement ?: return null
        val state = StringLiteralNavSettingsState.getInstance()
        if (!state.featureEnabled) return null
        val project = editor.project ?: return null

        val stringPsi = PsiTreeUtil.getParentOfType(sourceElement, GoStringLiteral::class.java, false)
            ?: return null
        val stringValue = stringPsi.decodedText

        val vFile = sourceElement.containingFile?.virtualFile ?: return null
        val basePath = project.basePath ?: return null
        val relPath = vFile.path.removePrefix(basePath).removePrefix("/")

        val results = mutableListOf<PsiElement>()
        for (rule in state.rules.filter { it.enabled }) {
            if (matchesCondition(stringValue, relPath, rule.sourceCondition)) {
                results += findTargets(project, rule.targetCondition)
            }
            if (rule.viceVersa && matchesCondition(stringValue, relPath, rule.targetCondition)) {
                results += findTargets(project, rule.sourceCondition)
            }
        }

        val deduped = results.distinctBy {
            (it.containingFile?.virtualFile?.path ?: "") + "@" + it.textOffset
        }
        if (deduped.isNotEmpty()) return deduped.toTypedArray()

        // Handler results override native navigation, so leave literals that already lead somewhere (e.g. file paths).
        if (resolvesNatively(sourceElement.containingFile, offset)) return null

        return StringOccurrenceSearch.find(stringPsi, state.matchMode, blacklistRegex())
            .map { StringOccurrenceTarget(it) }
            .takeIf { it.isNotEmpty() }
            ?.toTypedArray()
    }

    private fun resolvesNatively(file: PsiFile, offset: Int): Boolean {
        val reference = file.findReferenceAt(offset) ?: return false
        return if (reference is PsiPolyVariantReference) reference.multiResolve(false).isNotEmpty()
        else reference.resolve() != null
    }

    private fun blacklistRegex(): Regex? {
        val pattern = SmartGoToSettingsState.getInstance().implementationBlacklistRegex
        if (pattern.isBlank()) return null
        return try {
            Regex(pattern)
        } catch (_: PatternSyntaxException) {
            null
        }
    }

    override fun getActionText(context: DataContext): String? = null

    private fun matchesCondition(value: String, filePath: String, cond: NavCondition): Boolean {
        val globOk = cond.fileGlob.isBlank() || try {
            FileSystems.getDefault().getPathMatcher("glob:${cond.fileGlob}").matches(Paths.get(filePath))
        } catch (_: Exception) {
            false
        }
        if (!globOk) return false
        if (cond.regex.isBlank()) return true
        return try {
            Regex(cond.regex).containsMatchIn(value)
        } catch (_: PatternSyntaxException) {
            false
        }
    }

    /** Returns nothing when the condition matches too many places to choose from, e.g. `.*`. */
    private fun findTargets(
        project: com.intellij.openapi.project.Project,
        cond: NavCondition
    ): List<PsiElement> {
        if (cond.regex.isBlank()) return emptyList()
        val regex = try {
            Regex(cond.regex)
        } catch (_: PatternSyntaxException) {
            return emptyList()
        }
        val matcher = if (cond.fileGlob.isBlank()) null
        else try {
            FileSystems.getDefault().getPathMatcher("glob:${cond.fileGlob}")
        } catch (_: Exception) {
            null
        }

        val basePath = project.basePath ?: return emptyList()
        val psiManager = PsiManager.getInstance(project)
        val results = mutableListOf<PsiElement>()
        var tooBroad = false

        ProjectFileIndex.getInstance(project).iterateContent { vFile ->
            ProgressManager.checkCanceled()
            if (vFile.isDirectory || vFile.fileType.isBinary || vFile.length > 1_048_576L) {
                return@iterateContent true
            }
            val relPath = vFile.path.removePrefix(basePath).removePrefix("/")
            if (matcher != null && !matcher.matches(Paths.get(relPath))) return@iterateContent true

            val content = try {
                VfsUtil.loadText(vFile)
            } catch (_: Exception) {
                return@iterateContent true
            }
            // Count before touching PSI: parsing every matching file is what makes broad patterns freeze the IDE.
            val matches = regex.findAll(content).take(MAX_RULE_TARGETS - results.size + 1).toList()
            if (matches.isEmpty()) return@iterateContent true
            if (results.size + matches.size > MAX_RULE_TARGETS) {
                tooBroad = true
                return@iterateContent false
            }
            val psiFile = ReadAction.compute<PsiFile?, Throwable> { psiManager.findFile(vFile) }
                ?: return@iterateContent true

            matches.forEach { match ->
                val element = ReadAction.compute<PsiElement?, Throwable> {
                    psiFile.findElementAt(match.range.first)
                }
                if (element != null) results += element
            }
            true
        }
        if (tooBroad) {
            LOG.info("Ignoring string navigation condition '${cond.regex}': more than $MAX_RULE_TARGETS matches")
            return emptyList()
        }
        return results
    }

    private companion object {
        const val MAX_RULE_TARGETS = 1000
        val LOG = logger<StringLiteralNavHandler>()
    }
}
