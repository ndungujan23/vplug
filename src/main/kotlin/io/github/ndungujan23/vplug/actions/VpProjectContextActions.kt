package io.github.ndungujan23.vplug.actions

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.project.DumbAwareAction
import io.github.ndungujan23.vplug.VpIcons
import io.github.ndungujan23.vplug.run.VpSubcommand
import io.github.ndungujan23.vplug.run.VpTaskExecutionManager
import io.github.ndungujan23.vplug.services.VpWorkspaceService
import java.io.File

class VpRefreshWorkspaceAction : DumbAwareAction(
    "Vite+: Refresh Workspace",
    "Reload Vite+ monorepo packages, tasks, and toolchain",
    VpIcons.Action,
) {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        VpWorkspaceService.getInstance(project).refreshWorkspace()
    }
}

class VpCleanCacheAction : DumbAwareAction(
    "Vite+: Clean Task Cache",
    "Run vp cache clean in the workspace root",
    AllIcons.Actions.GC,
) {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        VpTaskExecutionManager.getInstance(project).executeSubcommand(VpSubcommand.CACHE_CLEAN)
    }
}

class VpRunCheckAction : DumbAwareAction(
    "Vite+: Run Check (Format + Lint + Typecheck)",
    "Run vp check across the workspace",
    AllIcons.Actions.Checked,
) {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        VpTaskExecutionManager.getInstance(project).executeSubcommand(VpSubcommand.CHECK)
    }
}

/**
 * Dynamic context menu submenu on folders/files in the Project View:
 * lists all Vite+ tasks belonging to the selected monorepo package!
 */
class VpRunPackageTaskActionGroup : ActionGroup("Vite+: Run Package Task", true) {

    init {
        templatePresentation.icon = VpIcons.Action
        templatePresentation.isHideGroupIfEmpty = true
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun getChildren(e: AnActionEvent?): Array<AnAction> {
        val project = e?.project ?: return EMPTY_ARRAY
        val vFile = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return EMPTY_ARRAY
        val graph = VpWorkspaceService.getInstance(project).latestTaskGraph ?: return EMPTY_ARRAY

        val wsRoot = File(graph.workspaceRoot).canonicalPath.replace('\\', '/').trimEnd('/')
        val targetPath = File(vFile.path).canonicalPath.replace('\\', '/').trimEnd('/')

        val relPath = when {
            targetPath == wsRoot -> "."
            targetPath.startsWith("$wsRoot/") -> targetPath.removePrefix("$wsRoot/")
            else -> return EMPTY_ARRAY
        }

        val pkgPath = graph.findPackagePathForFile(relPath) ?: return EMPTY_ARRAY
        val tasks = graph.tasksForPackage(pkgPath)
        if (tasks.isEmpty()) return EMPTY_ARRAY

        val pkgName = graph.packageDisplayName(pkgPath)
        val runActions = tasks.map { (_, task) ->
            object : DumbAwareAction(
                "${task.name} (${task.specifier})",
                "Run vp run ${task.specifier}",
                AllIcons.Actions.Execute,
            ) {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun actionPerformed(ev: AnActionEvent) {
                    VpTaskExecutionManager.getInstance(project).executeTask(task.specifier)
                }
            }
        }

        val dryRunActions = tasks.map { (_, task) ->
            object : DumbAwareAction(
                "Dry-Run Plan: ${task.name}",
                "Inspect execution & cache plan for ${task.specifier}",
                AllIcons.Actions.PreviewDetails,
            ) {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun actionPerformed(ev: AnActionEvent) {
                    VpDryRunInspectorService.getInstance(project).inspectAndShow(task.specifier, recursive = false)
                }
            }
        }

        val focusGraphAction = object : DumbAwareAction(
            "Focus '$pkgName' in Vite+ Graph",
            "Open Vite+ Dependency Graph focused on $pkgPath",
            AllIcons.Nodes.PpLibFolder,
        ) {
            override fun getActionUpdateThread() = ActionUpdateThread.BGT
            override fun actionPerformed(ev: AnActionEvent) {
                io.github.ndungujan23.vplug.graph.VpGraphService.getInstance(project).openGraph(pkgPath)
            }
        }

        return (runActions + Separator.getInstance() + focusGraphAction + Separator.create("Inspect Cache Plan") + dryRunActions).toTypedArray()
    }
}
