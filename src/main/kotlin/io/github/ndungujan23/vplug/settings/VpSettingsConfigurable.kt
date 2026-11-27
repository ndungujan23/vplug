package io.github.ndungujan23.vplug.settings

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import javax.swing.JComponent

class VpSettingsConfigurable(private val project: Project) : SearchableConfigurable {

    private val settings = VpProjectSettings.getInstance(project)

    private val vpExecutableField = TextFieldWithBrowseButton().apply {
        addBrowseFolderListener(
            project,
            FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor()
                .withTitle("Select Vite+ (vp) Executable")
        )
    }

    private val workspacePathField = TextFieldWithBrowseButton().apply {
        addBrowseFolderListener(
            project,
            FileChooserDescriptorFactory.createSingleFolderDescriptor()
                .withTitle("Select Vite+ Monorepo Root Folder")
        )
    }

    private val treeModeCombo = ComboBox(VpTreeViewMode.entries.toTypedArray()).apply {
        renderer = SimpleListCellRenderer.create { label, value, _ -> label.text = value?.label.orEmpty() }
    }

    private val cacheModeCombo = ComboBox(VpCacheMode.entries.toTypedArray()).apply {
        renderer = SimpleListCellRenderer.create { label, value, _ -> label.text = value?.label.orEmpty() }
    }

    private val showToolchainCheck = JBCheckBox("Show active Vite+ Toolchain & quick actions panel in Tool Window")

    override fun getId(): String = "io.github.ndungujan23.vplug.settings"
    override fun getDisplayName(): String = "Vite+"

    override fun createComponent(): JComponent {
        reset()
        return panel {
            group("Workspace & CLI Resolution") {
                row("Vite+ (vp) Executable:") {
                    cell(vpExecutableField)
                        .comment("Leave empty to auto-detect from node_modules/.bin, VP_HOME, ~/.local/share/vite-plus/bin, or PATH")
                        .align(AlignX.FILL)
                }
                row("Monorepo Root Directory:") {
                    cell(workspacePathField)
                        .comment("Leave empty to use the opened project root")
                        .align(AlignX.FILL)
                }
            }
            group("Tool Window & Task Runner Defaults") {
                row("Default Tree Grouping:") {
                    cell(treeModeCombo).align(AlignX.FILL)
                }
                row("Default Task Cache Flag:") {
                    cell(cacheModeCombo).align(AlignX.FILL)
                }
                row {
                    cell(showToolchainCheck)
                }
            }
        }
    }

    override fun isModified(): Boolean {
        return vpExecutableField.text.trim().ifEmpty { null } != settings.vpExecutablePath ||
            workspacePathField.text.trim().ifEmpty { null } != settings.workspacePath ||
            treeModeCombo.selectedItem != settings.treeViewMode ||
            cacheModeCombo.selectedItem != settings.defaultCacheMode ||
            showToolchainCheck.isSelected != settings.showToolchainPanel
    }

    override fun apply() {
        settings.vpExecutablePath = vpExecutableField.text
        settings.workspacePath = workspacePathField.text
        settings.treeViewMode = (treeModeCombo.selectedItem as? VpTreeViewMode) ?: VpTreeViewMode.BY_PACKAGE
        settings.defaultCacheMode = (cacheModeCombo.selectedItem as? VpCacheMode) ?: VpCacheMode.DEFAULT
        settings.showToolchainPanel = showToolchainCheck.isSelected
        settings.notifySettingsChanged()
    }

    override fun reset() {
        vpExecutableField.text = settings.vpExecutablePath.orEmpty()
        workspacePathField.text = settings.workspacePath.orEmpty()
        treeModeCombo.selectedItem = settings.treeViewMode
        cacheModeCombo.selectedItem = settings.defaultCacheMode
        showToolchainCheck.isSelected = settings.showToolchainPanel
    }
}
