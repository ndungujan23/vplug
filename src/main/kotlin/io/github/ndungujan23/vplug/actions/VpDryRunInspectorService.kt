package io.github.ndungujan23.vplug.actions

import com.intellij.icons.AllIcons
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.EDT
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.JBSplitter
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.tree.TreeUtil
import io.github.ndungujan23.vplug.models.VpPlanStep
import io.github.ndungujan23.vplug.models.VpPlanTask
import io.github.ndungujan23.vplug.models.VpRunPlan
import io.github.ndungujan23.vplug.run.VpTaskExecutionManager
import io.github.ndungujan23.vplug.services.VpCoroutineScopeService
import io.github.ndungujan23.vplug.services.VpWorkspaceService
import io.github.ndungujan23.vplug.settings.VpCacheMode
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Font
import java.awt.event.ActionEvent
import javax.swing.Action
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JTree
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Service(Service.Level.PROJECT)
class VpDryRunInspectorService(private val project: Project) {

    fun inspectAndShow(taskSpecifier: String, recursive: Boolean) {
        VpCoroutineScopeService.getInstance(project).cs.launch {
            val result = VpWorkspaceService.getInstance(project)
                .fetchDryRunPlan(taskSpecifier = taskSpecifier, recursive = recursive)

            withContext(Dispatchers.EDT) {
                result.fold(
                    onSuccess = { plan ->
                        VpDryRunPlanDialog(project, taskSpecifier, recursive, plan).show()
                    },
                    onFailure = { err ->
                        NotificationGroupManager.getInstance()
                            .getNotificationGroup("Vite+")
                            .createNotification(
                                "Vite+ Dry-Run Failed",
                                err.message ?: err.toString(),
                                NotificationType.ERROR,
                            )
                            .notify(project)
                    }
                )
            }
        }
    }

    companion object {
        fun getInstance(project: Project): VpDryRunInspectorService =
            project.getService(VpDryRunInspectorService::class.java)
    }
}

class VpDryRunPlanDialog(
    private val project: Project,
    private val taskSpecifier: String,
    private val recursive: Boolean,
    private val runPlan: VpRunPlan,
) : DialogWrapper(project, true) {

    private sealed class PlanNodeItem {
        data class TaskEntry(val taskId: String, val task: VpPlanTask) : PlanNodeItem()
        data class StepEntry(val stepIndex: Int, val step: VpPlanStep) : PlanNodeItem()
    }

    private val detailsArea = JBTextArea().apply {
        isEditable = false
        lineWrap = true
        wrapStyleWord = true
        font = Font(Font.MONOSPACED, Font.PLAIN, 12)
        border = JBUI.Borders.empty(8)
    }

    init {
        title = "Vite+ Execution & Cache Plan — ${if (recursive) "-r " else ""}$taskSpecifier"
        setOKButtonText("Run Task Now")
        init()
    }

    override fun createCenterPanel(): JComponent {
        val rootNode = DefaultMutableTreeNode("Execution Plan (${runPlan.plan.size} tasks)")
        var hitCount = 0
        var changedCount = 0
        var savedMsTotal = 0L

        for ((taskId, planTask) in topologicalOrder(runPlan)) {
            val taskNode = DefaultMutableTreeNode(PlanNodeItem.TaskEntry(taskId, planTask))
            planTask.parsedSteps().forEachIndexed { idx, step ->
                if (step is VpPlanStep.Command) {
                    when (step.cache?.status) {
                        "hit" -> {
                            hitCount++
                            savedMsTotal += (step.cache.savedDurationMs ?: 0L)
                        }
                        "changed", "noBaseline", "unknown" -> changedCount++
                    }
                }
                taskNode.add(DefaultMutableTreeNode(PlanNodeItem.StepEntry(idx + 1, step)))
            }
            rootNode.add(taskNode)
        }

        val summaryLabel = JBLabel(
            "Planned tasks: ${runPlan.plan.size}   •   Cache Hits: $hitCount (saves ~${savedMsTotal}ms)   •   Steps to Execute: $changedCount"
        ).apply {
            border = JBUI.Borders.empty(0, 0, 8, 0)
            font = font.deriveFont(Font.BOLD)
        }

        val planTree = Tree(DefaultTreeModel(rootNode)).apply {
            cellRenderer = object : ColoredTreeCellRenderer() {
                override fun customizeCellRenderer(
                    tree: JTree,
                    value: Any?,
                    selected: Boolean,
                    expanded: Boolean,
                    leaf: Boolean,
                    row: Int,
                    hasFocus: Boolean,
                ) {
                    val userObj = (value as? DefaultMutableTreeNode)?.userObject
                    when (userObj) {
                        is PlanNodeItem.TaskEntry -> {
                            icon = AllIcons.Nodes.Module
                            append(userObj.taskId, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
                            if (userObj.task.dependsOn.isNotEmpty()) {
                                append("  (after ${userObj.task.dependsOn.joinToString(", ")})", SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES)
                            }
                        }
                        is PlanNodeItem.StepEntry -> {
                            when (val st = userObj.step) {
                                is VpPlanStep.Command -> {
                                    val status = st.cache?.status ?: "builtin"
                                    icon = when (status) {
                                        "hit" -> AllIcons.RunConfigurations.TestPassed
                                        "changed" -> AllIcons.General.Warning
                                        "error" -> AllIcons.RunConfigurations.TestError
                                        else -> AllIcons.Actions.Execute
                                    }
                                    append("[${status.uppercase()}] ", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
                                    append(st.fullCommand, SimpleTextAttributes.REGULAR_ATTRIBUTES)
                                }
                                is VpPlanStep.Nested -> {
                                    icon = AllIcons.Actions.RunAll
                                    append("[NESTED] ", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
                                    append(st.expandedFrom, SimpleTextAttributes.REGULAR_ATTRIBUTES)
                                }
                            }
                        }
                        is String -> {
                            icon = AllIcons.Actions.PreviewDetails
                            append(userObj, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
                        }
                    }
                }
            }
        }

        planTree.addTreeSelectionListener {
            val selectedObj = (planTree.lastSelectedPathComponent as? DefaultMutableTreeNode)?.userObject
            detailsArea.text = formatDetails(selectedObj)
            detailsArea.caretPosition = 0
        }

        TreeUtil.expandAll(planTree)
        detailsArea.text = "Select any task or step on the left to inspect its command, dependencies, and cache fingerprint diff."

        val splitter = JBSplitter(false, 0.52f).apply {
            firstComponent = ScrollPaneFactory.createScrollPane(planTree)
            secondComponent = ScrollPaneFactory.createScrollPane(detailsArea)
            preferredSize = Dimension(840, 480)
        }

        return JPanel(BorderLayout()).apply {
            add(summaryLabel, BorderLayout.NORTH)
            add(splitter, BorderLayout.CENTER)
        }
    }

    override fun createLeftSideActions(): Array<Action> {
        val runNoCache = object : DialogWrapperAction("Run Without Cache (--no-cache)") {
            override fun doAction(e: ActionEvent?) {
                VpTaskExecutionManager.getInstance(project).executeTask(
                    taskSpecifier = taskSpecifier,
                    recursive = recursive,
                    cacheMode = VpCacheMode.NO_CACHE,
                )
                close(OK_EXIT_CODE)
            }
        }
        return arrayOf(runNoCache)
    }

    override fun doOKAction() {
        VpTaskExecutionManager.getInstance(project).executeTask(
            taskSpecifier = taskSpecifier,
            recursive = recursive,
        )
        super.doOKAction()
    }

    private fun formatDetails(selectedObj: Any?): String {
        return when (selectedObj) {
            is PlanNodeItem.TaskEntry -> buildString {
                appendLine("Task ID:      ${selectedObj.taskId}")
                appendLine("Package:      ${selectedObj.task.packagePath}")
                appendLine("Task Name:    ${selectedObj.task.name}")
                appendLine("Depends On:   ${selectedObj.task.dependsOn.joinToString(", ").ifEmpty { "(none)" }}")
                appendLine("Steps Count:  ${selectedObj.task.steps.size}")
            }
            is PlanNodeItem.StepEntry -> when (val s = selectedObj.step) {
                is VpPlanStep.Command -> buildString {
                    appendLine("Step #${selectedObj.stepIndex}: Command Step")
                    appendLine("Command:      ${s.fullCommand}")
                    s.cwd?.let { appendLine("Working Dir:  $it") }
                    s.hook?.let { appendLine("Lifecycle:    $it") }
                    appendLine()
                    val cache = s.cache
                    if (cache == null) {
                        appendLine("Cache Status: Built-in shell step (not separately cached)")
                    } else {
                        appendLine("Cache Status: ${cache.status.uppercase()}")
                        cache.savedDurationMs?.let { appendLine("Baseline Duration: ${it}ms") }
                        cache.message?.let { appendLine("Message: $it") }
                        if (cache.changes.isNotEmpty()) {
                            appendLine()
                            appendLine("Invalidated / Changed Inputs:")
                            cache.changes.forEach { ch -> appendLine("  • $ch") }
                            if (cache.changesPartial) {
                                appendLine("  (Additional file changes omitted)")
                            }
                        }
                    }
                }
                is VpPlanStep.Nested -> buildString {
                    appendLine("Step #${selectedObj.stepIndex}: Nested vp run")
                    appendLine("Expanded From: ${s.expandedFrom}")
                    appendLine("Nested Tasks:  ${s.nestedTaskIds.joinToString(", ")}")
                }
            }
            else -> "Workspace Root: ${runPlan.workspaceRoot}\nPlanned Tasks: ${runPlan.plan.size}"
        }
    }

    companion object {
        fun topologicalOrder(plan: VpRunPlan): List<Pair<String, VpPlanTask>> {
            val visited = mutableSetOf<String>()
            val ordered = mutableListOf<Pair<String, VpPlanTask>>()

            fun visit(id: String) {
                if (!visited.add(id)) return
                val task = plan.plan[id] ?: return
                for (dep in task.dependsOn) {
                    visit(dep)
                }
                ordered.add(id to task)
            }

            for (id in plan.plan.keys.sorted()) {
                visit(id)
            }
            return ordered
        }
    }
}
