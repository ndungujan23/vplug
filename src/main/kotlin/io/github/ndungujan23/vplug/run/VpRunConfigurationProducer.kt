package io.github.ndungujan23.vplug.run

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.actions.LazyRunConfigurationProducer
import com.intellij.execution.configurations.ConfigurationFactory
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiElement
import io.github.ndungujan23.vplug.psi.VpPsiTaskDetector

class VpRunConfigurationProducer : LazyRunConfigurationProducer<VpCommandConfiguration>() {

    override fun getConfigurationFactory(): ConfigurationFactory =
        VpCommandConfigurationType.getFactory()

    override fun setupConfigurationFromContext(
        configuration: VpCommandConfiguration,
        context: ConfigurationContext,
        sourceElement: Ref<PsiElement>,
    ): Boolean {
        val element = context.location?.psiElement ?: return false
        val detected = VpPsiTaskDetector.detectTaskFromContext(element) ?: return false
        sourceElement.set(element)

        configuration.runSettings = configuration.runSettings.copy(
            subcommand = VpSubcommand.RUN,
            taskSpecifier = detected.specifier,
            recursive = false,
            transitive = false,
        )
        configuration.setGeneratedName()
        return true
    }

    override fun isConfigurationFromContext(
        configuration: VpCommandConfiguration,
        context: ConfigurationContext,
    ): Boolean {
        val element = context.location?.psiElement ?: return false
        val detected = VpPsiTaskDetector.detectTaskFromContext(element) ?: return false
        val s = configuration.runSettings
        return s.subcommand == VpSubcommand.RUN &&
            s.taskSpecifier == detected.specifier &&
            !s.recursive &&
            !s.transitive
    }
}
