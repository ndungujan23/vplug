package io.github.ndungujan23.vplug.search

import com.intellij.icons.AllIcons
import com.intellij.ide.actions.searcheverywhere.PossibleSlowContributor
import com.intellij.ide.actions.searcheverywhere.SearchEverywhereContributor
import com.intellij.ide.actions.searcheverywhere.SearchEverywhereContributorFactory
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.EDT
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.codeStyle.NameUtil
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.SimpleTextAttributes
import com.intellij.util.Processor
import io.github.ndungujan23.vplug.actions.VpScaffoldDialog
import io.github.ndungujan23.vplug.run.VpTaskExecutionManager
import io.github.ndungujan23.vplug.services.VpCoroutineScopeService
import io.github.ndungujan23.vplug.services.VpWorkspaceService
import java.io.File
import javax.swing.JList
import javax.swing.ListCellRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface VpSearchItem {
    data class PackageItem(val name: String, val path: String, val workspaceRoot: String) : VpSearchItem
    data class TaskItem(val specifier: String, val command: String, val recursive: Boolean = false) : VpSearchItem
    data class TemplateItem(val templateId: String, val description: String) : VpSearchItem
}

class VpSearchEverywhereContributorFactory : SearchEverywhereContributorFactory<VpSearchItem> {
    override fun createContributor(initEvent: AnActionEvent): SearchEverywhereContributor<VpSearchItem> =
        VpSearchEverywhereContributor(initEvent)
}

class VpSearchEverywhereContributor(event: AnActionEvent) :
    SearchEverywhereContributor<VpSearchItem>, PossibleSlowContributor {

    private val project = event.project

    override fun getSearchProviderId(): String = javaClass.name
    override fun getGroupName(): String = "Vite+"
    override fun getSortWeight(): Int = 150
    override fun showInFindResults(): Boolean = true

    override fun getElementsRenderer(): ListCellRenderer<in VpSearchItem> =
        object : ColoredListCellRenderer<VpSearchItem>() {
            override fun customizeCellRenderer(
                list: JList<out VpSearchItem>,
                value: VpSearchItem,
                index: Int,
                selected: Boolean,
                hasFocus: Boolean,
            ) {
                when (value) {
                    is VpSearchItem.PackageItem -> {
                        icon = AllIcons.Nodes.Module
                        append(value.name, SimpleTextAttributes.REGULAR_ATTRIBUTES, true)
                        append("  Vite+ package · ${value.path}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                    }
                    is VpSearchItem.TaskItem -> {
                        icon = if (value.recursive) AllIcons.Actions.RunAll else AllIcons.Actions.Execute
                        val label = if (value.recursive) "-r ${value.specifier}" else value.specifier
                        append(label, SimpleTextAttributes.REGULAR_ATTRIBUTES, true)
                        append("  vp run · ${value.command.take(50)}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                    }
                    is VpSearchItem.TemplateItem -> {
                        icon = AllIcons.General.Add
                        append(value.templateId, SimpleTextAttributes.REGULAR_ATTRIBUTES, true)
                        append("  vp create · ${value.description}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                    }
                }
            }
        }

    override fun processSelectedItem(
        selected: VpSearchItem,
        modifiers: Int,
        searchText: String,
    ): Boolean {
        val proj = project ?: return false
        VpCoroutineScopeService.getInstance(proj).cs.launch {
            withContext(Dispatchers.EDT) {
                when (selected) {
                    is VpSearchItem.PackageItem -> {
                        val dir = if (selected.path == ".") File(selected.workspaceRoot) else File(selected.workspaceRoot, selected.path)
                        val file = listOf("vite.config.ts", "package.json")
                            .map { File(dir, it) }
                            .firstOrNull { it.isFile } ?: return@withContext
                        val vf = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file) ?: return@withContext
                        FileEditorManager.getInstance(proj).openFile(vf, true)
                    }
                    is VpSearchItem.TaskItem -> {
                        VpTaskExecutionManager.getInstance(proj).executeTask(
                            taskSpecifier = selected.specifier,
                            recursive = selected.recursive,
                        )
                    }
                    is VpSearchItem.TemplateItem -> {
                        VpScaffoldDialog(proj, initialTemplate = selected.templateId).show()
                    }
                }
            }
        }
        return true
    }

    override fun fetchElements(
        pattern: String,
        progressIndicator: ProgressIndicator,
        consumer: Processor<in VpSearchItem>,
    ) {
        val proj = project ?: return
        if (pattern.isBlank()) return
        val matcher = NameUtil.buildMatcher("*$pattern*").build()
        val graph = VpWorkspaceService.getInstance(proj).latestTaskGraph

        if (graph != null) {
            for ((path, _) in graph.packages.entries.sortedBy { it.key }) {
                progressIndicator.checkCanceled()
                val name = graph.packageDisplayName(path)
                if (matcher.matches(name) || matcher.matches(path)) {
                    if (!consumer.process(VpSearchItem.PackageItem(name, path, graph.workspaceRoot))) return
                }
            }

            for (taskName in graph.uniqueTaskNames()) {
                progressIndicator.checkCanceled()
                if (matcher.matches(taskName) || matcher.matches("-r $taskName")) {
                    if (!consumer.process(VpSearchItem.TaskItem(taskName, "recursive across workspace", recursive = true))) return
                }
            }

            for (task in graph.tasks.values.sortedBy { it.specifier }) {
                progressIndicator.checkCanceled()
                if (matcher.matches(task.specifier) || matcher.matches(task.name)) {
                    if (!consumer.process(VpSearchItem.TaskItem(task.specifier, task.commandDisplay))) return
                }
            }
        }

        val templates = listOf(
            "vite:application" to "Scaffold a new Vite+ application",
            "vite:library" to "Scaffold a new Vite+ library package",
            "vite:generator" to "Scaffold a workspace code generator",
            "vite:monorepo" to "Scaffold a new Vite+ monorepo",
        )
        for ((tpl, desc) in templates) {
            progressIndicator.checkCanceled()
            if (matcher.matches(tpl)) {
                if (!consumer.process(VpSearchItem.TemplateItem(tpl, desc))) return
            }
        }
    }
}
