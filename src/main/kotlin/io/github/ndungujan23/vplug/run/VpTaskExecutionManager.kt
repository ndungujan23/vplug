package io.github.ndungujan23.vplug.run

import com.intellij.execution.Executor
import com.intellij.execution.ProgramRunnerUtil
import com.intellij.execution.RunManager
import com.intellij.execution.RunnerAndConfigurationSettings
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.impl.RunDialog
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.util.execution.ParametersListUtil
import io.github.ndungujan23.vplug.services.VpTrust
import io.github.ndungujan23.vplug.settings.VpCacheMode

@Service(Service.Level.PROJECT)
class VpTaskExecutionManager(private val project: Project) {

    fun executeTask(
        taskSpecifier: String,
        recursive: Boolean = false,
        transitive: Boolean = false,
        filter: String = "",
        cacheMode: VpCacheMode = VpCacheMode.DEFAULT,
        additionalArgs: String = "",
        executor: Executor = DefaultRunExecutor.getRunExecutorInstance(),
    ) {
        val settings = VpRunSettings(
            subcommand = VpSubcommand.RUN,
            taskSpecifier = taskSpecifier,
            recursive = recursive,
            transitive = transitive,
            filter = filter,
            cacheMode = cacheMode,
            additionalArguments = additionalArgs,
        )
        executeSettings(settings, executor)
    }

    fun executeSubcommand(
        subcommand: VpSubcommand,
        taskSpecifier: String = "",
        additionalArgs: String = "",
        executor: Executor = DefaultRunExecutor.getRunExecutorInstance(),
    ) {
        val settings = VpRunSettings(
            subcommand = subcommand,
            taskSpecifier = taskSpecifier,
            additionalArguments = additionalArgs,
        )
        executeSettings(settings, executor)
    }

    fun executeRawArgs(
        args: List<String>,
        executor: Executor = DefaultRunExecutor.getRunExecutorInstance(),
    ) {
        if (args.isEmpty()) return
        val first = args.first()
        val rest = args.drop(1)

        val settings = when (first) {
            "run" -> parseRunArgsToSettings(rest)
            "check" -> VpRunSettings(subcommand = VpSubcommand.CHECK, additionalArguments = ParametersListUtil.join(rest))
            "test" -> VpRunSettings(subcommand = VpSubcommand.TEST, additionalArguments = ParametersListUtil.join(rest))
            "dev" -> VpRunSettings(subcommand = VpSubcommand.DEV, additionalArguments = ParametersListUtil.join(rest))
            "build" -> VpRunSettings(subcommand = VpSubcommand.BUILD, additionalArguments = ParametersListUtil.join(rest))
            "pack" -> VpRunSettings(subcommand = VpSubcommand.PACK, additionalArguments = ParametersListUtil.join(rest))
            "cache" -> if (rest.firstOrNull() == "clean") {
                VpRunSettings(subcommand = VpSubcommand.CACHE_CLEAN, additionalArguments = ParametersListUtil.join(rest.drop(1)))
            } else {
                VpRunSettings(subcommand = VpSubcommand.CUSTOM, taskSpecifier = ParametersListUtil.join(args))
            }
            else -> VpRunSettings(subcommand = VpSubcommand.CUSTOM, taskSpecifier = ParametersListUtil.join(args))
        }
        executeSettings(settings, executor)
    }

    fun executeSettings(
        settings: VpRunSettings,
        executor: Executor = DefaultRunExecutor.getRunExecutorInstance(),
    ) {
        if (!VpTrust.ensureTrusted(project)) return
        val runnerAndConfig = getOrCreateConfiguration(settings)
        val runManager = RunManager.getInstance(project)
        runManager.selectedConfiguration = runnerAndConfig
        ProgramRunnerUtil.executeConfiguration(runnerAndConfig, executor)
    }

    fun openEditConfigurationDialog(settings: VpRunSettings) {
        val runnerAndConfig = getOrCreateConfiguration(settings)
        val runManager = RunManager.getInstance(project)
        if (RunDialog.editConfiguration(project, runnerAndConfig, "Edit Vite+ Configuration")) {
            runManager.addConfiguration(runnerAndConfig)
            runManager.selectedConfiguration = runnerAndConfig
        }
    }

    fun getOrCreateConfiguration(targetSettings: VpRunSettings): RunnerAndConfigurationSettings {
        val runManager = RunManager.getInstance(project)
        val factory = VpCommandConfigurationType.getFactory()
        val existing = runManager
            .getConfigurationSettingsList(VpCommandConfigurationType.getInstance())
            .firstOrNull { cfgSettings ->
                val cfg = cfgSettings.configuration as? VpCommandConfiguration ?: return@firstOrNull false
                cfg.runSettings == targetSettings
            }
        if (existing != null) return existing

        val created = runManager.createConfiguration(targetSettings.suggestedConfigurationName(), factory)
        val vpConfig = created.configuration as VpCommandConfiguration
        vpConfig.runSettings = targetSettings.copy()
        vpConfig.setGeneratedName()
        runManager.setTemporaryConfiguration(created)
        return created
    }

    companion object {
        fun getInstance(project: Project): VpTaskExecutionManager =
            project.getService(VpTaskExecutionManager::class.java)

        fun parseRunArgsToSettings(tokens: List<String>): VpRunSettings {
            var recursive = false
            var transitive = false
            var parallel = false
            var filter = ""
            var cacheMode = VpCacheMode.DEFAULT
            var specifier: String? = null
            val trailing = mutableListOf<String>()

            var i = 0
            while (i < tokens.size) {
                val tok = tokens[i]
                if (specifier != null) {
                    trailing.add(tok)
                    i++
                    continue
                }
                when (tok) {
                    "-r", "--recursive" -> recursive = true
                    "-t", "--transitive" -> transitive = true
                    "--parallel" -> parallel = true
                    "--cache" -> cacheMode = VpCacheMode.FORCE_CACHE
                    "--no-cache" -> cacheMode = VpCacheMode.NO_CACHE
                    "-F", "--filter" -> {
                        if (i + 1 < tokens.size) {
                            filter = tokens[++i]
                        }
                    }
                    else -> {
                        if (tok.startsWith("--filter=")) {
                            filter = tok.removePrefix("--filter=")
                        } else if (!tok.startsWith("-")) {
                            specifier = tok
                        } else {
                            trailing.add(tok)
                        }
                    }
                }
                i++
            }

            return VpRunSettings(
                subcommand = VpSubcommand.RUN,
                taskSpecifier = specifier.orEmpty(),
                recursive = recursive,
                transitive = transitive,
                filter = filter,
                cacheMode = cacheMode,
                parallel = parallel,
                additionalArguments = ParametersListUtil.join(trailing),
            )
        }
    }
}
