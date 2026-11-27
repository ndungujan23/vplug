package io.github.ndungujan23.vplug.run

import com.intellij.execution.configuration.EnvironmentVariablesComponent
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.RawCommandLineEditor
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.ui.ComponentWithEmptyText
import io.github.ndungujan23.vplug.settings.VpCacheMode
import javax.swing.JComponent

class VpRunConfigurationEditor(private val project: Project) :
    SettingsEditor<VpCommandConfiguration>() {

    private val subcommandCombo = ComboBox(VpSubcommand.entries.toTypedArray()).apply {
        renderer = SimpleListCellRenderer.create { label, value, _ -> label.text = value?.displayName.orEmpty() }
    }

    private val taskSpecifierField = JBTextField().apply {
        emptyText.text = "e.g. apps/website#dev, packages/utils#build, or build"
    }

    private val recursiveCheckBox = JBCheckBox("Recursive (-r / --recursive)")
    private val transitiveCheckBox = JBCheckBox("Transitive (-t / --transitive)")
    private val parallelCheckBox = JBCheckBox("Parallel (--parallel)")

    private val filterField = JBTextField().apply {
        emptyText.text = "Optional --filter pattern, e.g. @acme/* or ./packages/*"
    }

    private val cacheModeCombo = ComboBox(VpCacheMode.entries.toTypedArray()).apply {
        renderer = SimpleListCellRenderer.create { label, value, _ -> label.text = value?.label.orEmpty() }
    }

    private val workingDirField = TextFieldWithBrowseButton().apply {
        addBrowseFolderListener(
            project,
            FileChooserDescriptorFactory.createSingleFolderDescriptor()
                .withTitle("Select Vite+ Working Directory")
        )
    }

    private val additionalArgsField = RawCommandLineEditor().apply {
        (textField as? ComponentWithEmptyText)?.emptyText?.text =
            "Additional task or CLI args, e.g. --fix or --watch"
    }

    private val envVarsComponent = EnvironmentVariablesComponent()

    override fun resetEditorFrom(configuration: VpCommandConfiguration) {
        val s = configuration.runSettings
        subcommandCombo.selectedItem = s.subcommand
        taskSpecifierField.text = s.taskSpecifier
        recursiveCheckBox.isSelected = s.recursive
        transitiveCheckBox.isSelected = s.transitive
        parallelCheckBox.isSelected = s.parallel
        filterField.text = s.filter
        cacheModeCombo.selectedItem = s.cacheMode
        workingDirField.text = s.workingDirectory
        additionalArgsField.text = s.additionalArguments
        envVarsComponent.envData = s.environmentVariables
    }

    override fun applyEditorTo(configuration: VpCommandConfiguration) {
        configuration.runSettings = VpRunSettings(
            subcommand = (subcommandCombo.selectedItem as? VpSubcommand) ?: VpSubcommand.RUN,
            taskSpecifier = taskSpecifierField.text.trim(),
            recursive = recursiveCheckBox.isSelected,
            transitive = transitiveCheckBox.isSelected,
            filter = filterField.text.trim(),
            cacheMode = (cacheModeCombo.selectedItem as? VpCacheMode) ?: VpCacheMode.DEFAULT,
            parallel = parallelCheckBox.isSelected,
            workingDirectory = workingDirField.text.trim(),
            additionalArguments = additionalArgsField.text.trim(),
            environmentVariables = envVarsComponent.envData,
        )
    }

    override fun createEditor(): JComponent = panel {
        row("Command:") {
            cell(subcommandCombo).align(AlignX.FILL)
        }
        row("Task / Target:") {
            cell(taskSpecifierField)
                .comment("Vite+ task specifier (<packagePath>#<taskName> or <taskName>), or file/path args for check/test")
                .align(AlignX.FILL)
        }
        group("Monorepo Task Scheduling (vp run)") {
            row {
                cell(recursiveCheckBox)
                cell(transitiveCheckBox)
                cell(parallelCheckBox)
            }
            row("Package Filter:") {
                cell(filterField).align(AlignX.FILL)
            }
            row("Task Cache:") {
                cell(cacheModeCombo).align(AlignX.FILL)
            }
        }
        row("Working Directory:") {
            cell(workingDirField)
                .comment("Leave empty to use the Vite+ workspace root")
                .align(AlignX.FILL)
        }
        row("Additional Arguments:") {
            cell(additionalArgsField).align(AlignX.FILL)
        }
        row(envVarsComponent.label) {
            cell(envVarsComponent.component).align(AlignX.FILL)
        }
    }
}
