package io.github.ndungujan23.vplug.run

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.CommandLineState
import com.intellij.execution.filters.TextConsoleBuilderFactory
import com.intellij.execution.process.KillableColoredProcessHandler
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessTerminatedListener
import com.intellij.execution.runners.ExecutionEnvironment
import io.github.ndungujan23.vplug.cli.VpExecutable
import io.github.ndungujan23.vplug.services.VpTrust
import io.github.ndungujan23.vplug.settings.VpProjectSettings
import java.io.File

class VpCommandLineState(
    environment: ExecutionEnvironment,
    private val configuration: VpCommandConfiguration,
) : CommandLineState(environment) {

    init {
        consoleBuilder = TextConsoleBuilderFactory.getInstance().createBuilder(environment.project)
    }

    override fun startProcess(): ProcessHandler {
        val project = environment.project
        if (!VpTrust.isTrusted(project)) {
            throw ExecutionException("This project is not trusted. Trust it to run Vite+ commands.")
        }
        val settings = configuration.runSettings
        val workspaceRoot = settings.workingDirectory.trim().takeIf { it.isNotEmpty() && File(it).isDirectory }
            ?: VpExecutable.resolveWorkspaceRoot(project)
            ?: throw ExecutionException("Could not determine Vite+ workspace directory.")

        val fallbackCacheMode = VpProjectSettings.getInstance(project).defaultCacheMode
        val cliArgs = settings.toCliParameters(fallbackCacheMode)

        val cmd = VpExecutable.createCommandLine(
            project = project,
            workspaceRoot = workspaceRoot,
            arguments = cliArgs,
            extraEnv = settings.environmentVariables.envs,
            passParentEnvs = settings.environmentVariables.isPassParentEnvs,
        )

        val handler = KillableColoredProcessHandler(cmd)
        ProcessTerminatedListener.attach(handler)
        return handler
    }
}
