package io.github.ndungujan23.vplug.graph

import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.components.Service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import io.github.ndungujan23.vplug.VpIcons

@Service(Service.Level.PROJECT)
class VpGraphService(private val project: Project) {

    private var graphVirtualFile: VpGraphVirtualFile? = null

    fun openGraph(focusPackage: String? = null) {
        val file = graphVirtualFile ?: VpGraphVirtualFile("Vite+ Graph", focusPackage).also {
            graphVirtualFile = it
        }
        file.focusPackage = focusPackage
        OpenFileDescriptor(project, file).navigate(true)
        FileEditorManager.getInstance(project).getAllEditors(file).filterIsInstance<VpGraphFileEditor>().forEach {
            it.updateFocus(focusPackage)
        }
    }

    companion object {
        fun getInstance(project: Project): VpGraphService =
            project.getService(VpGraphService::class.java)
    }
}

class VpOpenGraphAction : DumbAwareAction(
    "Vite+: View Dependency & Task Graph",
    "Open the interactive Vite+ workspace dependency and task graph",
    VpIcons.Action,
) {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        VpGraphService.getInstance(project).openGraph(null)
    }
}
