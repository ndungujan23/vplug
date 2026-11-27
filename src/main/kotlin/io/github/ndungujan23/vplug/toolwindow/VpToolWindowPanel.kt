package io.github.ndungujan23.vplug.toolwindow

import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.ide.DefaultTreeExpander
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.application.EDT
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.ui.JBColor
import com.intellij.ui.JBSplitter
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.tree.TreeUtil
import io.github.ndungujan23.vplug.VpIcons
import io.github.ndungujan23.vplug.models.VpToolchainGraph
import io.github.ndungujan23.vplug.run.VpSubcommand
import io.github.ndungujan23.vplug.run.VpTaskExecutionManager
import io.github.ndungujan23.vplug.services.VpCoroutineScopeService
import io.github.ndungujan23.vplug.services.VpWorkspaceService
import io.github.ndungujan23.vplug.services.VpWorkspaceState
import io.github.ndungujan23.vplug.settings.VpProjectSettings
import io.github.ndungujan23.vplug.settings.VpTreeViewMode
import io.github.ndungujan23.vplug.toolwindow.tree.VpTree
import io.github.ndungujan23.vplug.toolwindow.tree.VpTreeStructure
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.Font
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import com.intellij.ide.trustedProjects.TrustedProjects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VpToolWindowPanel(
    private val project: Project,
    private val onOpenGraph: ((focusPackage: String?) -> Unit)? = null,
    private val onInspectDryRun: ((specifier: String, recursive: Boolean) -> Unit)? = null,
    private val onOpenScaffold: (() -> Unit)? = null,
) : SimpleToolWindowPanel(true, true), Disposable {

    private val tree = VpTree()
    private val treeStructure = VpTreeStructure(
        tree = tree,
        project = project,
        parentDisposable = this,
        onInspectDryRun = onInspectDryRun,
        onFocusGraphPackage = onOpenGraph,
    )
    private val treeScrollPane = ScrollPaneFactory.createScrollPane(tree, true)

    private val splitter = JBSplitter(true, "VPLUG.TOOLWINDOW.SPLITTER", 0.76f)
    private val centerContainer = JPanel(BorderLayout())
    private val toolchainContainer = JPanel(BorderLayout())
    private var stateJob: Job? = null

    init {
        toolbar = createToolbarComponent()
        centerContainer.add(splitter, BorderLayout.CENTER)
        setContent(centerContainer)

        val scope = VpCoroutineScopeService.getInstance(project).cs
        stateJob = scope.launch {
            VpWorkspaceService.getInstance(project).state.collect { wsState ->
                withContext(Dispatchers.EDT) {
                    renderState(wsState)
                }
            }
        }
    }

    /** Re-renders the current state without re-running the CLI (e.g. after a view-only setting change). */
    fun rerender() = renderState(VpWorkspaceService.getInstance(project).state.value)

    private fun renderState(wsState: VpWorkspaceState) {
        when (wsState) {
            is VpWorkspaceState.Untrusted -> {
                splitter.firstComponent = createUntrustedPanel()
                splitter.secondComponent = null
            }

            is VpWorkspaceState.Loading -> {
                splitter.firstComponent = createMessagePanel(
                    title = "Scanning Vite+ Workspace...",
                    body = "Resolving packages, scripts, vite.config.ts tasks, and active toolchain.",
                    showRefresh = false,
                )
                splitter.secondComponent = null
            }

            is VpWorkspaceState.NoVpBinary -> {
                splitter.firstComponent = createMessagePanel(
                    title = "Vite+ (vp) CLI Not Found",
                    body = "vplug could not locate the <code>vp</code> executable in <code>~/.local/share/vite-plus/bin</code>, <code>node_modules/.bin</code>, or <code>PATH</code>.",
                    showRefresh = true,
                    showInstallDocs = true,
                )
                splitter.secondComponent = null
            }

            is VpWorkspaceState.NotVitePlusWorkspace -> {
                splitter.firstComponent = createNotVitePlusPanel()
                splitter.secondComponent = null
            }

            is VpWorkspaceState.Error -> {
                splitter.firstComponent = createMessagePanel(
                    title = "Failed to Load Vite+ Task Graph",
                    body = "<code>${escapeHtml(wsState.message.take(400))}</code>",
                    showRefresh = true,
                )
                splitter.secondComponent = null
            }

            is VpWorkspaceState.Ready -> {
                treeStructure.updateGraph(wsState.taskGraph)
                splitter.firstComponent = treeScrollPane
                if (VpProjectSettings.getInstance(project).showToolchainPanel) {
                    updateToolchainPanel(wsState.toolchain)
                    splitter.secondComponent = toolchainContainer
                } else {
                    splitter.secondComponent = null
                }
            }
        }
        centerContainer.revalidate()
        centerContainer.repaint()
    }

    private fun updateToolchainPanel(toolchain: VpToolchainGraph?) {
        toolchainContainer.removeAll()
        toolchainContainer.border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, JBColor.border()),
            JBUI.Borders.empty(6, 8),
        )

        val header = JPanel(BorderLayout()).apply {
            isOpaque = false
            val versionBadge = toolchain?.source?.vitePlusVersion?.let { "v$it" } ?: "active"
            val titleLabel = JBLabel("Vite+ Toolchain ($versionBadge)", VpIcons.Action, JBLabel.LEFT).apply {
                font = font.deriveFont(Font.BOLD)
            }
            add(titleLabel, BorderLayout.WEST)

            val quickButtons = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 0)).apply {
                isOpaque = false
                add(JButton("vp check --fix").apply {
                    toolTipText = "Run Oxfmt + Oxlint + Typecheck with auto-fix"
                    addActionListener {
                        VpTaskExecutionManager.getInstance(project)
                            .executeSubcommand(VpSubcommand.CHECK, additionalArgs = "--fix")
                    }
                })
                add(JButton("Clean Cache").apply {
                    toolTipText = "Run vp cache clean"
                    addActionListener {
                        VpTaskExecutionManager.getInstance(project)
                            .executeSubcommand(VpSubcommand.CACHE_CLEAN)
                    }
                })
            }
            add(quickButtons, BorderLayout.EAST)
        }

        val chipsText = if (toolchain != null && toolchain.nodes.isNotEmpty()) {
            val keyTools = listOf("vite", "rolldown", "vitest", "oxlint", "oxfmt", "tsdown", "oxc")
            val summary = toolchain.nodes
                .filter { it.id in keyTools || it.name in keyTools }
                .joinToString("  •  ") { "<b>${escapeHtml(it.name)}</b> ${escapeHtml(it.displayVersion)}" }
            "<html><span style='font-size:11px;'>$summary</span></html>"
        } else {
            "<html><span style='color:gray;'>Run Refresh to inspect bundled Vite+ tools.</span></html>"
        }

        val bodyLabel = JBLabel(chipsText).apply {
            border = JBUI.Borders.emptyTop(4)
        }

        toolchainContainer.add(header, BorderLayout.NORTH)
        toolchainContainer.add(bodyLabel, BorderLayout.CENTER)
    }

    private fun createToolbarComponent(): JComponent {
        val expander = DefaultTreeExpander(tree)
        val group = DefaultActionGroup()

        group.add(object : DumbAwareAction("Refresh Vite+ Workspace", "Reload packages, tasks, and toolchain", AllIcons.Actions.Refresh) {
            override fun getActionUpdateThread() = ActionUpdateThread.BGT
            override fun actionPerformed(e: AnActionEvent) {
                VpWorkspaceService.getInstance(project).refreshWorkspace()
            }
        })

        group.addSeparator()

        group.add(object : DumbAwareAction("Run vp check", "Run formatting, linting, and type-checking across the workspace", AllIcons.Actions.Checked) {
            override fun getActionUpdateThread() = ActionUpdateThread.BGT
            override fun actionPerformed(e: AnActionEvent) {
                VpTaskExecutionManager.getInstance(project).executeSubcommand(VpSubcommand.CHECK)
            }
        })

        if (onOpenGraph != null) {
            group.add(object : DumbAwareAction("Open Vite+ Dependency & Task Graph", "Visualize monorepo packages and task dependencies", AllIcons.Nodes.PpLibFolder) {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun actionPerformed(e: AnActionEvent) {
                    onOpenGraph.invoke(null)
                }
            })
        }

        if (onOpenScaffold != null) {
            group.add(object : DumbAwareAction("Scaffold with Vite+ (vp create)", "Create a new monorepo app, library, or generator", AllIcons.General.Add) {
                override fun getActionUpdateThread() = ActionUpdateThread.BGT
                override fun actionPerformed(e: AnActionEvent) {
                    onOpenScaffold.invoke()
                }
            })
        }

        group.addSeparator()

        val viewModeSubMenu = DefaultActionGroup("Tree Grouping Mode", true).apply {
            templatePresentation.icon = AllIcons.Actions.GroupByPackage
            for (mode in VpTreeViewMode.entries) {
                add(object : ToggleAction(mode.label) {
                    override fun getActionUpdateThread() = ActionUpdateThread.BGT
                    override fun isSelected(e: AnActionEvent): Boolean =
                        VpProjectSettings.getInstance(project).treeViewMode == mode

                    override fun setSelected(e: AnActionEvent, state: Boolean) {
                        if (state) {
                            val settings = VpProjectSettings.getInstance(project)
                            settings.treeViewMode = mode
                            VpWorkspaceService.getInstance(project).latestTaskGraph?.let {
                                treeStructure.updateGraph(it)
                            }
                        }
                    }
                })
            }
        }
        group.add(viewModeSubMenu)

        group.add(object : DumbAwareAction("Expand All", "Expand all tree nodes", AllIcons.Actions.Expandall) {
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
            override fun actionPerformed(e: AnActionEvent) = expander.expandAll()
        })

        group.add(object : DumbAwareAction("Collapse All", "Collapse all tree nodes", AllIcons.Actions.Collapseall) {
            override fun getActionUpdateThread() = ActionUpdateThread.EDT
            override fun actionPerformed(e: AnActionEvent) = TreeUtil.collapseAll(tree, 1)
        })

        val toolbar = ActionManager.getInstance().createActionToolbar("VpToolWindowToolbar", group, true)
        toolbar.targetComponent = this
        return toolbar.component
    }

    private fun createUntrustedPanel(): JComponent = panel {
        indent {
            row { text("<h3>Project Not Trusted</h3>") }
            row {
                text(
                    "vplug runs the project's <code>vp</code> binary to read packages and tasks, which can execute " +
                        "code from this repository. Nothing runs until you trust the project."
                )
            }
            row {
                button("Trust Project and Load") {
                    TrustedProjects.setProjectTrusted(project, true)
                    VpWorkspaceService.getInstance(project).refreshWorkspace()
                }
            }
        }
    }

    private fun createNotVitePlusPanel(): JComponent = panel {
        indent {
            row {
                text("<h3>No Vite+ Workspace Detected</h3>")
            }
            row {
                text(
                    "Migrate this project with <code>vp migrate</code>, scaffold a package, or set a custom monorepo subfolder in Settings."
                )
            }
            row {
                button("Run vp migrate") {
                    VpTaskExecutionManager.getInstance(project).executeSubcommand(VpSubcommand.MIGRATE)
                }
                button("Vite+ Settings...") {
                    ShowSettingsUtil.getInstance().showSettingsDialog(project, "Vite+")
                }
                button("Refresh") {
                    VpWorkspaceService.getInstance(project).refreshWorkspace()
                }
            }
        }
    }

    private fun createMessagePanel(
        title: String,
        body: String,
        showRefresh: Boolean,
        showInstallDocs: Boolean = false,
    ): JComponent = panel {
        indent {
            row {
                text("<h3>$title</h3>")
            }
            row {
                text(body)
            }
            if (showRefresh || showInstallDocs) {
                row {
                    if (showRefresh) {
                        button("Refresh Workspace") {
                            VpWorkspaceService.getInstance(project).refreshWorkspace()
                        }
                        button("Configure Vite+ Settings...") {
                            ShowSettingsUtil.getInstance().showSettingsDialog(project, "Vite+")
                        }
                    }
                    if (showInstallDocs) {
                        link("Vite+ Installation Guide") {
                            BrowserUtil.browse("https://viteplus.dev/guide/")
                        }.align(Align.CENTER)
                    }
                }
            }
        }
    }

    override fun dispose() {
        stateJob?.cancel()
    }

    private fun escapeHtml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
