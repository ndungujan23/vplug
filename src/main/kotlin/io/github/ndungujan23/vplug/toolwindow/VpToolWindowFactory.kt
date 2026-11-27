package io.github.ndungujan23.vplug.toolwindow

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import io.github.ndungujan23.vplug.actions.VpDryRunInspectorService
import io.github.ndungujan23.vplug.actions.VpScaffoldDialog
import io.github.ndungujan23.vplug.graph.VpGraphService
import io.github.ndungujan23.vplug.settings.VpProjectSettings

class VpToolWindowFactory : ToolWindowFactory, DumbAware {

    override suspend fun isApplicableAsync(project: Project): Boolean = true

    override fun shouldBeAvailable(project: Project): Boolean = true

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = VpToolWindowPanel(
            project = project,
            onOpenGraph = { pkg -> VpGraphService.getInstance(project).openGraph(pkg) },
            onInspectDryRun = { spec, rec -> VpDryRunInspectorService.getInstance(project).inspectAndShow(spec, rec) },
            onOpenScaffold = { VpScaffoldDialog(project).show() },
        )
        val content = toolWindow.contentManager.factory.createContent(panel, null, false)
        content.isCloseable = false
        content.setDisposer(panel)
        toolWindow.contentManager.addContent(content)

        val gearActions = DefaultActionGroup(
            object : ToggleAction("Show Toolchain & Quick Actions Bar") {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun isSelected(e: AnActionEvent): Boolean =
                    VpProjectSettings.getInstance(project).showToolchainPanel

                override fun setSelected(e: AnActionEvent, state: Boolean) {
                    val settings = VpProjectSettings.getInstance(project)
                    settings.showToolchainPanel = state
                    panel.rerender()
                }
            },
            object : DumbAwareAction("Vite+ Settings...") {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun actionPerformed(e: AnActionEvent) {
                    ShowSettingsUtil.getInstance().showSettingsDialog(project, "Vite+")
                }
            },
        )
        toolWindow.setAdditionalGearActions(gearActions)
    }
}
