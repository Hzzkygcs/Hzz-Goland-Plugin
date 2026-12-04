package com.hzz.tools.hzzhelper.stringnav

import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile

/** A found literal, holding everything the popup shows so that rendering never touches PSI. */
data class StringOccurrence(val file: VirtualFile, val offset: Int, val lineText: String, val location: String) {
    fun navigate(project: Project) = OpenFileDescriptor(project, file, offset).navigate(true)
}
