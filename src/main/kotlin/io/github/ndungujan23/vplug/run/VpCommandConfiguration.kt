package io.github.ndungujan23.vplug.run

import com.intellij.execution.Executor
import com.intellij.execution.configuration.EnvironmentVariablesData
import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.execution.configurations.LocatableConfigurationBase
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.RunProfileState
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.project.Project
import io.github.ndungujan23.vplug.settings.VpCacheMode
import org.jdom.Element

class VpCommandConfiguration(project: Project, factory: ConfigurationFactory) :
    LocatableConfigurationBase<RunProfileState>(project, factory, "Vite+") {

    var runSettings: VpRunSettings = VpRunSettings()

    override fun getState(executor: Executor, environment: ExecutionEnvironment): RunProfileState =
        VpCommandLineState(environment, this)

    override fun getConfigurationEditor(): SettingsEditor<out RunConfiguration> =
        VpRunConfigurationEditor(project)

    override fun suggestedName(): String = runSettings.suggestedConfigurationName()

    override fun writeExternal(element: Element) {
        super.writeExternal(element)
        element.writeOpt("subcommand", runSettings.subcommand.name)
        element.writeOpt("taskSpecifier", runSettings.taskSpecifier)
        element.writeOpt("recursive", runSettings.recursive.toString())
        element.writeOpt("transitive", runSettings.transitive.toString())
        element.writeOpt("filter", runSettings.filter)
        element.writeOpt("cacheMode", runSettings.cacheMode.name)
        element.writeOpt("parallel", runSettings.parallel.toString())
        element.writeOpt("workingDirectory", runSettings.workingDirectory)
        element.writeOpt("additionalArguments", runSettings.additionalArguments)
        runSettings.environmentVariables.writeExternal(element)
    }

    override fun readExternal(element: Element) {
        super.readExternal(element)
        val sub = element.readOpt("subcommand")?.let {
            runCatching { VpSubcommand.valueOf(it) }.getOrNull()
        } ?: VpSubcommand.RUN
        val cache = element.readOpt("cacheMode")?.let {
            runCatching { VpCacheMode.valueOf(it) }.getOrNull()
        } ?: VpCacheMode.DEFAULT

        runSettings = VpRunSettings(
            subcommand = sub,
            taskSpecifier = element.readOpt("taskSpecifier").orEmpty(),
            recursive = element.readOpt("recursive")?.toBooleanStrictOrNull() ?: false,
            transitive = element.readOpt("transitive")?.toBooleanStrictOrNull() ?: false,
            filter = element.readOpt("filter").orEmpty(),
            cacheMode = cache,
            parallel = element.readOpt("parallel")?.toBooleanStrictOrNull() ?: false,
            workingDirectory = element.readOpt("workingDirectory").orEmpty(),
            additionalArguments = element.readOpt("additionalArguments").orEmpty(),
            environmentVariables = EnvironmentVariablesData.readExternal(element),
        )
    }
}

private fun Element.writeOpt(name: String, value: String) {
    val opt = Element("option")
    opt.setAttribute("name", name)
    opt.setAttribute("value", value)
    addContent(opt)
}

private fun Element.readOpt(name: String): String? =
    children.firstOrNull { it.name == "option" && it.getAttributeValue("name") == name }
        ?.getAttributeValue("value")
