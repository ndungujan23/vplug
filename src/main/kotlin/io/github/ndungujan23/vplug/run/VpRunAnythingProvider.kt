package io.github.ndungujan23.vplug.run

import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.ide.actions.runAnything.RunAnythingAction
import com.intellij.ide.actions.runAnything.RunAnythingUtil
import com.intellij.ide.actions.runAnything.activity.RunAnythingCommandLineProvider
import com.intellij.ide.actions.runAnything.items.RunAnythingItemBase
import com.intellij.openapi.actionSystem.DataContext
import io.github.ndungujan23.vplug.VpIcons
import io.github.ndungujan23.vplug.services.VpWorkspaceService
import javax.swing.Icon

class VpRunAnythingProvider : RunAnythingCommandLineProvider() {

    override fun getIcon(value: String): Icon = VpIcons.Action

    override fun getHelpGroupTitle(): String = "Vite+"

    override fun getCompletionGroupTitle(): String = "Vite+ (vp)"

    override fun getHelpCommandPlaceholder(): String = "vp run <pkg#task> | vp check | vp test"

    override fun getHelpCommand(): String = HELP_COMMAND

    override fun getHelpIcon(): Icon = VpIcons.Action

    override fun getMainListItem(dataContext: DataContext, value: String) =
        RunAnythingItemBase(getCommand(value), VpIcons.Action)

    override fun run(dataContext: DataContext, commandLine: CommandLine): Boolean {
        val project = RunAnythingUtil.fetchProject(dataContext)
        val args = commandLine.parameters
        if (args.isEmpty()) return false
        val executor = dataContext.getData(RunAnythingAction.EXECUTOR_KEY)
            ?: DefaultRunExecutor.getRunExecutorInstance()
        VpTaskExecutionManager.getInstance(project).executeRawArgs(args, executor)
        return true
    }

    override fun suggestCompletionVariants(
        dataContext: DataContext,
        commandLine: CommandLine,
    ): Sequence<String> {
        val project = RunAnythingUtil.fetchProject(dataContext)
        // Read cached snapshot without blocking EDT
        val graph = VpWorkspaceService.getInstance(project).latestTaskGraph

        val staticCommands = listOf(
            "check",
            "check --fix",
            "test",
            "dev",
            "build",
            "pack",
            "cache clean",
            "migrate",
        )

        val taskCommands = buildList {
            if (graph != null) {
                for (taskName in graph.uniqueTaskNames()) {
                    add("run -r $taskName")
                }
                for (task in graph.tasks.values.sortedBy { it.specifier }) {
                    add("run ${task.specifier}")
                }
            }
        }

        return (staticCommands + taskCommands).asSequence()
    }

    companion object {
        const val HELP_COMMAND = "vp"
    }
}
