package io.github.ndungujan23.vplug.toolwindow.tree

import com.intellij.icons.AllIcons
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.treeStructure.CachingSimpleNode
import com.intellij.ui.treeStructure.SimpleNode
import io.github.ndungujan23.vplug.VpIcons
import io.github.ndungujan23.vplug.models.VpPackage
import io.github.ndungujan23.vplug.models.VpTask
import io.github.ndungujan23.vplug.models.VpTaskGraph
import io.github.ndungujan23.vplug.settings.VpTreeViewMode

sealed class VpSimpleNode(parent: SimpleNode?) : CachingSimpleNode(parent) {

    class Root(
        private val graph: VpTaskGraph,
        private val viewMode: VpTreeViewMode,
    ) : VpSimpleNode(null) {
        init {
            icon = VpIcons.Action
        }

        override fun getName(): String = graph.packageDisplayName(".")

        override fun buildChildren(): Array<SimpleNode> {
            val sections = mutableListOf<SimpleNode>()

            val commonTaskNames = graph.uniqueTaskNames()
            if (commonTaskNames.isNotEmpty() && graph.packages.size > 1) {
                sections.add(RecursiveTasksSection(this, commonTaskNames))
            }

            when (viewMode) {
                VpTreeViewMode.BY_PACKAGE -> {
                    val rootTasks = graph.tasksForPackage(".")
                    if (rootTasks.isNotEmpty()) {
                        sections.add(WorkspaceRootSection(this, graph, rootTasks))
                    }
                    sections.add(PackagesListSection(this, graph))
                }
                VpTreeViewMode.BY_FOLDER -> {
                    val rootTasks = graph.tasksForPackage(".")
                    if (rootTasks.isNotEmpty()) {
                        sections.add(WorkspaceRootSection(this, graph, rootTasks))
                    }
                    sections.add(PackagesFolderSection(this, graph))
                }
                VpTreeViewMode.BY_TASK -> {
                    sections.add(TasksGroupedByNameSection(this, graph))
                }
            }

            return sections.toTypedArray()
        }
    }

    class RecursiveTasksSection(
        parent: SimpleNode,
        private val taskNames: List<String>,
    ) : VpSimpleNode(parent) {
        init {
            icon = VpIcons.TaskGroup
            presentation.addText("Recursive Workspace Tasks ", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
            presentation.addText("(-r)", SimpleTextAttributes.GRAYED_ATTRIBUTES)
        }

        override fun getName(): String = "Recursive Workspace Tasks"

        override fun buildChildren(): Array<SimpleNode> =
            taskNames.map { RecursiveTaskNode(this, it) }.toTypedArray()
    }

    class RecursiveTaskNode(
        parent: SimpleNode,
        val taskName: String,
    ) : VpSimpleNode(parent) {
        init {
            icon = AllIcons.Actions.RunAll
            presentation.addText(taskName, SimpleTextAttributes.REGULAR_ATTRIBUTES)
            presentation.addText("  vp run -r $taskName", SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES)
        }

        override fun getName(): String = taskName
        override fun buildChildren(): Array<SimpleNode> = NO_CHILDREN
    }

    class WorkspaceRootSection(
        parent: SimpleNode,
        private val graph: VpTaskGraph,
        private val rootTasks: List<Pair<String, VpTask>>,
    ) : VpSimpleNode(parent) {
        init {
            icon = AllIcons.Nodes.HomeFolder
            presentation.addText("Workspace Root ", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
            presentation.addText("(${graph.packageDisplayName(".")})", SimpleTextAttributes.GRAYED_ATTRIBUTES)
        }

        override fun getName(): String = "Workspace Root"

        override fun buildChildren(): Array<SimpleNode> =
            rootTasks.map { (id, task) -> TaskNode(this, id, task, ".") }.toTypedArray()
    }

    class PackagesListSection(
        parent: SimpleNode,
        private val graph: VpTaskGraph,
    ) : VpSimpleNode(parent) {
        private val nonRootPackages = graph.packages.entries
            .filter { it.key != "." }
            .sortedBy { graph.packageDisplayName(it.key) }

        init {
            icon = AllIcons.Nodes.ModuleGroup
            presentation.addText("Packages ", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
            presentation.addText("(${nonRootPackages.size})", SimpleTextAttributes.GRAYED_ATTRIBUTES)
        }

        override fun getName(): String = "Packages"

        override fun buildChildren(): Array<SimpleNode> =
            nonRootPackages.map { (path, pkg) ->
                PackageNode(this, path, pkg, graph)
            }.toTypedArray()
    }

    class PackagesFolderSection(
        parent: SimpleNode,
        private val graph: VpTaskGraph,
    ) : VpSimpleNode(parent) {
        private val nonRootPaths = graph.packages.keys.filter { it != "." }.sorted()

        init {
            icon = AllIcons.Nodes.Folder
            presentation.addText("Workspace Folders ", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
            presentation.addText("(${nonRootPaths.size} packages)", SimpleTextAttributes.GRAYED_ATTRIBUTES)
        }

        override fun getName(): String = "Workspace Folders"

        override fun buildChildren(): Array<SimpleNode> =
            buildFolderChildren(this, "", nonRootPaths, graph)
    }

    class FolderGroupNode(
        parent: SimpleNode,
        val folderPrefix: String,
        private val displayFolder: String,
        private val childPaths: List<String>,
        private val graph: VpTaskGraph,
    ) : VpSimpleNode(parent) {
        init {
            icon = AllIcons.Nodes.Folder
            presentation.addText(displayFolder, SimpleTextAttributes.REGULAR_ATTRIBUTES)
        }

        override fun getName(): String = displayFolder

        override fun buildChildren(): Array<SimpleNode> =
            buildFolderChildren(this, folderPrefix, childPaths, graph)
    }

    class TasksGroupedByNameSection(
        parent: SimpleNode,
        private val graph: VpTaskGraph,
    ) : VpSimpleNode(parent) {
        private val taskNames = graph.uniqueTaskNames()

        init {
            icon = AllIcons.Nodes.ConfigFolder
            presentation.addText("Tasks by Name ", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
            presentation.addText("(${taskNames.size})", SimpleTextAttributes.GRAYED_ATTRIBUTES)
        }

        override fun getName(): String = "Tasks by Name"

        override fun buildChildren(): Array<SimpleNode> =
            taskNames.map { name -> TaskNameGroupNode(this, name, graph) }.toTypedArray()
    }

    class TaskNameGroupNode(
        parent: SimpleNode,
        val taskName: String,
        private val graph: VpTaskGraph,
    ) : VpSimpleNode(parent) {
        private val matchingTasks = graph.tasks.entries
            .filter { it.value.name == taskName }
            .sortedBy { it.value.packagePath }

        init {
            icon = VpIcons.TaskGroup
            presentation.addText(taskName, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
            presentation.addText("  (${matchingTasks.size} packages)", SimpleTextAttributes.GRAYED_ATTRIBUTES)
        }

        override fun getName(): String = taskName

        override fun buildChildren(): Array<SimpleNode> =
            matchingTasks.map { (taskId, task) ->
                val pkgTitle = graph.packageDisplayName(task.packagePath)
                TaskNode(this, taskId, task, task.packagePath, overrideTitle = "${pkgTitle} (${task.specifier})")
            }.toTypedArray()
    }

    class PackageNode(
        parent: SimpleNode,
        val packagePath: String,
        val pkg: VpPackage,
        private val graph: VpTaskGraph,
    ) : VpSimpleNode(parent) {
        private val packageTasks = graph.tasksForPackage(packagePath)
        private val depsCount = pkg.allWorkspaceDependencies.size

        init {
            icon = AllIcons.Nodes.Module
            val title = graph.packageDisplayName(packagePath)
            presentation.addText(title, SimpleTextAttributes.REGULAR_ATTRIBUTES)
            if (title != packagePath) {
                presentation.addText("  $packagePath", SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES)
            }
            if (depsCount > 0) {
                presentation.addText("  [$depsCount deps]", SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES)
            }
            presentation.tooltip = buildString {
                append("Package: $title ($packagePath)")
                if (pkg.allWorkspaceDependencies.isNotEmpty()) {
                    append("\nWorkspace deps: ${pkg.allWorkspaceDependencies.joinToString(", ")}")
                }
            }
        }

        override fun getName(): String = graph.packageDisplayName(packagePath)

        override fun buildChildren(): Array<SimpleNode> =
            packageTasks.map { (id, task) -> TaskNode(this, id, task, packagePath) }.toTypedArray()
    }

    class TaskNode(
        parent: SimpleNode,
        val taskId: String,
        val task: VpTask,
        val packagePath: String,
        overrideTitle: String? = null,
    ) : VpSimpleNode(parent) {
        private val label = overrideTitle ?: task.name

        init {
            icon = AllIcons.Actions.Execute
            presentation.addText(label, SimpleTextAttributes.REGULAR_ATTRIBUTES)
            if (task.commandDisplay.isNotBlank()) {
                presentation.addText("  ${task.commandDisplay.take(60)}", SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES)
            }
            if (task.dependsOn.isNotEmpty()) {
                presentation.addText("  -> ${task.dependsOn.size} deps", SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES)
            }
            presentation.tooltip = buildString {
                append("Task: ${task.specifier}")
                if (task.commandDisplay.isNotBlank()) {
                    append("\nCommand: ${task.commandDisplay}")
                }
                if (task.dependsOn.isNotEmpty()) {
                    append("\nDepends on: ${task.dependsOn.joinToString(", ")}")
                }
            }
        }

        override fun getName(): String = label
        override fun buildChildren(): Array<SimpleNode> = NO_CHILDREN
    }

    companion object {
        private fun buildFolderChildren(
            parent: SimpleNode,
            currentPrefix: String,
            paths: List<String>,
            graph: VpTaskGraph,
        ): Array<SimpleNode> {
            val directPackages = mutableListOf<SimpleNode>()
            val groupedSubfolders = LinkedHashMap<String, MutableList<String>>()

            for (path in paths) {
                val remainder = if (currentPrefix.isEmpty()) path else path.removePrefix("$currentPrefix/")
                val slashIdx = remainder.indexOf('/')
                if (slashIdx < 0) {
                    val pkg = graph.packages[path] ?: continue
                    directPackages.add(PackageNode(parent, path, pkg, graph))
                } else {
                    val head = remainder.substring(0, slashIdx)
                    groupedSubfolders.getOrPut(head) { mutableListOf() }.add(path)
                }
            }

            val folderNodes = groupedSubfolders.map { (folderName, subPaths) ->
                val nextPrefix = if (currentPrefix.isEmpty()) folderName else "$currentPrefix/$folderName"
                FolderGroupNode(parent, nextPrefix, folderName, subPaths, graph)
            }

            return (folderNodes + directPackages).toTypedArray()
        }
    }
}
