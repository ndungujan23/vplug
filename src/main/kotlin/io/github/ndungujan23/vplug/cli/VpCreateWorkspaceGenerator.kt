package io.github.ndungujan23.vplug.cli

import com.intellij.execution.util.ExecUtil
import com.intellij.facet.ui.ValidationResult
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.module.Module
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.DirectoryProjectGenerator
import com.intellij.platform.ProjectGeneratorPeer
import com.intellij.ui.components.JBLabel
import com.intellij.ui.dsl.builder.panel
import io.github.ndungujan23.vplug.VpIcons
import io.github.ndungujan23.vplug.VplugBundle
import io.github.ndungujan23.vplug.services.VpWorkspaceService
import java.io.File
import javax.swing.Icon
import javax.swing.JComponent

/**
 * Adds "Vite+ Monorepo" to WebStorm's New Project screen.
 * Runs `vp create vite:monorepo --directory <dirName> --no-interactive` from the parent directory
 * (respecting `vp create`'s relative-directory rule).
 */
class VpCreateWorkspaceGenerator : DirectoryProjectGenerator<Unit> {

    override fun getName(): String = VplugBundle.message("create.vp.monorepo.name")

    override fun getLogo(): Icon = VpIcons.Action

    override fun getDescription(): String = VplugBundle.message("create.vp.monorepo.description")

    override fun validate(baseDirPath: String): ValidationResult {
        val vp = VpExecutable.findVpExecutable(null)
            ?: return ValidationResult("Vite+ CLI ('vp') was not found. Install Vite+ first (https://viteplus.dev).")
        if (!File(vp).canExecute()) {
            return ValidationResult("Vite+ binary at $vp is not executable.")
        }
        return ValidationResult.OK
    }

    override fun generateProject(
        project: Project,
        baseDir: VirtualFile,
        settings: Unit,
        module: Module,
    ) {
        val targetIoDir = File(baseDir.path)
        val parentDir = targetIoDir.parentFile ?: return
        val dirName = targetIoDir.name

        ProgressManager.getInstance().run(object : Task.Backgroundable(
            project,
            "Scaffolding Vite+ Monorepo ($dirName)...",
            true,
        ) {
            override fun run(indicator: ProgressIndicator) {
                runCatching {
                    val cmd = VpExecutable.createCommandLine(
                        project = project,
                        workspaceRoot = parentDir.absolutePath,
                        arguments = listOf(
                            "create",
                            "vite:monorepo",
                            "--directory",
                            dirName,
                            "--no-interactive",
                        ),
                    )
                    val out = ExecUtil.execAndGetOutput(cmd, 180_000)
                    baseDir.refresh(false, true)
                    if (out.exitCode != 0) {
                        error((out.stderr + "\n" + out.stdout).trim())
                    }
                    VpWorkspaceService.getInstance(project).refreshWorkspace()
                }.onFailure { err ->
                    NotificationGroupManager.getInstance()
                        .getNotificationGroup("Vite+")
                        .createNotification(
                            "Vite+ Monorepo Scaffolding Issue",
                            err.message ?: err.toString(),
                            NotificationType.WARNING,
                        )
                        .notify(project)
                }
            }
        })
    }

    override fun createPeer(): ProjectGeneratorPeer<Unit> = object : ProjectGeneratorPeer<Unit> {
        @Suppress("OVERRIDE_DEPRECATION") // still the only abstract hook on 2025.3
        override fun getComponent(): JComponent = panel {
            row {
                cell(JBLabel("Creates a new Vite+ monorepo (apps/*, packages/*, vite.config.ts, pnpm-workspace.yaml) using vp create vite:monorepo."))
            }
        }

        override fun buildUI(settingsStep: com.intellij.ide.util.projectWizard.SettingsStep) {
            settingsStep.addSettingsComponent(component)
        }

        override fun getSettings(): Unit = Unit
        override fun validate(): com.intellij.openapi.ui.ValidationInfo? = null
        override fun isBackgroundJobRunning(): Boolean = false
    }
}
