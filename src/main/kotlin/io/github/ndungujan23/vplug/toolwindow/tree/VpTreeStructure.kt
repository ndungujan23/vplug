package io.github.ndungujan23.vplug.toolwindow.tree

import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonShortcuts
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.application.EDT
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.ui.ClickListener
import com.intellij.ui.PopupHandler
import com.intellij.ui.tree.AsyncTreeModel
import com.intellij.ui.tree.StructureTreeModel
import com.intellij.ui.treeStructure.NullNode
import com.intellij.ui.treeStructure.SimpleNode
import com.intellij.ui.treeStructure.SimpleTreeStructure
import com.intellij.util.ui.tree.TreeUtil
import io.github.ndungujan23.vplug.models.VpTaskGraph
import io.github.ndungujan23.vplug.run.VpRunSettings
import io.github.ndungujan23.vplug.run.VpSubcommand
import io.github.ndungujan23.vplug.run.VpTaskExecutionManager
import io.github.ndungujan23.vplug.services.VpCoroutineScopeService
import io.github.ndungujan23.vplug.settings.VpCacheMode
import io.github.ndungujan23.vplug.settings.VpProjectSettings
import java.awt.event.MouseEvent
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VpTreeStructure(
    val tree: VpTree,
    private val project: Project,
    parentDisposable: Disposable,
    private val onInspectDryRun: ((specifier: String, recursive: Boolean) -> Unit)? = null,
    private val onFocusGraphPackage: ((packagePath: String?) -> Unit)? = null,
) : SimpleTreeStructure() {

    private val treeModel = StructureTreeModel(this, parentDisposable)
    private var root: SimpleNode = NullNode()
    private var currentGraph: VpTaskGraph? = null

    init {
        tree.model = AsyncTreeModel(treeModel, parentDisposable)
        TreeUtil.installActions(tree)
        installInteractions()
    }

    override fun getRootElement(): Any = root

    fun updateGraph(graph: VpTaskGraph) {
        currentGraph = graph
        val viewMode = VpProjectSettings.getInstance(project).treeViewMode
        VpCoroutineScopeService.getInstance(project).cs.launch {
            root = VpSimpleNode.Root(graph, viewMode)
            withContext(Dispatchers.EDT) {
                treeModel.invalidateAsync().thenRun {
                    TreeUtil.expand(tree, 2)
                }
            }
        }
    }

    private fun installInteractions() {
        val runAction = object : DumbAwareAction("Run Vite+ Task", "Execute selected task via vp run", AllIcons.Actions.Execute) {
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
            override fun update(e: AnActionEvent) {
                val settings = selectedRunSettings()
                e.presentation.isEnabledAndVisible = settings != null
                if (settings != null) {
                    e.presentation.text = "Run '${settings.suggestedConfigurationName()}'"
                }
            }

            override fun actionPerformed(e: AnActionEvent) {
                val settings = selectedRunSettings() ?: return
                VpTaskExecutionManager.getInstance(project)
                    .executeSettings(settings, DefaultRunExecutor.getRunExecutorInstance())
            }
        }
        runAction.registerCustomShortcutSet(CommonShortcuts.ENTER, tree)

        val runNoCacheAction = object : DumbAwareAction(
            "Run Without Cache (--no-cache)",
            "Force task execution bypassing Vite+ cache",
            AllIcons.Actions.Rerun,
        ) {
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabledAndVisible = selectedRunSettings() != null
            }

            override fun actionPerformed(e: AnActionEvent) {
                val settings = selectedRunSettings()?.copy(cacheMode = VpCacheMode.NO_CACHE) ?: return
                VpTaskExecutionManager.getInstance(project).executeSettings(settings)
            }
        }

        val editConfigAction = object : DumbAwareAction(
            "Edit Run Configuration...",
            "Customize flags, filter, and environment variables before running",
            AllIcons.Actions.EditSource,
        ) {
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabledAndVisible = selectedRunSettings() != null
            }

            override fun actionPerformed(e: AnActionEvent) {
                val settings = selectedRunSettings() ?: return
                VpTaskExecutionManager.getInstance(project).openEditConfigurationDialog(settings)
            }
        }

        val dryRunAction = object : DumbAwareAction(
            "Inspect Execution & Cache Plan (Dry Run)",
            "Run vp run --dry-run --json -v to inspect topological order and cache status",
            AllIcons.Actions.PreviewDetails,
        ) {
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabledAndVisible = onInspectDryRun != null && selectedDryRunTarget() != null
            }

            override fun actionPerformed(e: AnActionEvent) {
                val (specifier, recursive) = selectedDryRunTarget() ?: return
                onInspectDryRun?.invoke(specifier, recursive)
            }
        }

        val openPackageConfigAction = object : DumbAwareAction(
            "Open Package Configuration",
            "Open package.json or vite.config.ts for this package",
            AllIcons.Actions.MenuOpen,
        ) {
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabledAndVisible = selectedPackagePath() != null
            }

            override fun actionPerformed(e: AnActionEvent) {
                val pkgPath = selectedPackagePath() ?: return
                val wsRoot = currentGraph?.workspaceRoot ?: return
                val pkgDir = if (pkgPath == ".") File(wsRoot) else File(wsRoot, pkgPath)
                val targetFile = listOf("vite.config.ts", "vite.config.js", "package.json")
                    .map { File(pkgDir, it) }
                    .firstOrNull { it.isFile }
                    ?: return
                val vf = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(targetFile) ?: return
                FileEditorManager.getInstance(project).openFile(vf, true)
            }
        }

        val focusInGraphAction = object : DumbAwareAction(
            "Focus in Vite+ Dependency Graph",
            "Open the interactive workspace graph focused on this package",
            AllIcons.Nodes.PpLibFolder,
        ) {
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabledAndVisible = onFocusGraphPackage != null && selectedPackagePath() != null
            }

            override fun actionPerformed(e: AnActionEvent) {
                val pkgPath = selectedPackagePath() ?: return
                onFocusGraphPackage?.invoke(pkgPath)
            }
        }

        val actions = mutableListOf<AnAction>(
            runAction,
            runNoCacheAction,
            editConfigAction,
            Separator.getInstance(),
            dryRunAction,
            focusInGraphAction,
            openPackageConfigAction,
        )
        ActionManager.getInstance().getAction("io.github.ndungujan23.vplug.actions.VpScaffoldAction")?.let {
            actions.add(Separator.getInstance())
            actions.add(it)
        }

        val group = DefaultActionGroup(actions)
        PopupHandler.installPopupMenu(tree, group, "VpToolWindowPopup")

        object : ClickListener() {
            override fun onClick(event: MouseEvent, clickCount: Int): Boolean {
                if (event.button == MouseEvent.BUTTON1 && clickCount == 2) {
                    val settings = selectedRunSettings()
                    if (settings != null) {
                        VpTaskExecutionManager.getInstance(project).executeSettings(settings)
                        return true
                    }
                }
                return false
            }
        }.installOn(tree)
    }

    private fun selectedRunSettings(): VpRunSettings? {
        return when (val node = tree.selectedVpNode) {
            is VpSimpleNode.TaskNode -> VpRunSettings(
                subcommand = VpSubcommand.RUN,
                taskSpecifier = node.task.specifier,
            )
            is VpSimpleNode.RecursiveTaskNode -> VpRunSettings(
                subcommand = VpSubcommand.RUN,
                taskSpecifier = node.taskName,
                recursive = true,
            )
            is VpSimpleNode.TaskNameGroupNode -> VpRunSettings(
                subcommand = VpSubcommand.RUN,
                taskSpecifier = node.taskName,
                recursive = true,
            )
            else -> null
        }
    }

    private fun selectedDryRunTarget(): Pair<String, Boolean>? {
        return when (val node = tree.selectedVpNode) {
            is VpSimpleNode.TaskNode -> node.task.specifier to false
            is VpSimpleNode.RecursiveTaskNode -> node.taskName to true
            is VpSimpleNode.TaskNameGroupNode -> node.taskName to true
            else -> null
        }
    }

    private fun selectedPackagePath(): String? {
        return when (val node = tree.selectedVpNode) {
            is VpSimpleNode.PackageNode -> node.packagePath
            is VpSimpleNode.TaskNode -> node.packagePath
            is VpSimpleNode.WorkspaceRootSection -> "."
            is VpSimpleNode.Root -> "."
            else -> null
        }
    }
}
