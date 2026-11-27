package io.github.ndungujan23.vplug.run

import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.SimpleConfigurationType
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.NotNullLazyValue
import io.github.ndungujan23.vplug.VpIcons
import io.github.ndungujan23.vplug.VplugBundle

class VpCommandConfigurationType :
    SimpleConfigurationType(
        ID,
        VplugBundle.message("run.configuration.name"),
        VplugBundle.message("run.configuration.description"),
        NotNullLazyValue.createValue { VpIcons.Action },
    ) {

    override fun createTemplateConfiguration(project: Project): RunConfiguration =
        VpCommandConfiguration(project, this)

    companion object {
        const val ID = "VitePlusCommandConfiguration"

        fun getInstance(): VpCommandConfigurationType =
            ConfigurationTypeUtil.findConfigurationType(VpCommandConfigurationType::class.java)

        fun getFactory(): ConfigurationFactory = getInstance().configurationFactories.first()
    }
}
