package io.github.ndungujan23.vplug.actions

import com.intellij.execution.ExecutionListener
import com.intellij.execution.ExecutionManager
import com.intellij.execution.ProgramRunnerUtil
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import io.github.ndungujan23.vplug.VpIcons
import io.github.ndungujan23.vplug.cli.VpExecutable
import io.github.ndungujan23.vplug.run.VpRunSettings
import io.github.ndungujan23.vplug.run.VpSubcommand
import io.github.ndungujan23.vplug.run.VpTaskExecutionManager
import com.intellij.util.execution.ParametersListUtil
import io.github.ndungujan23.vplug.services.VpTrust
import io.github.ndungujan23.vplug.services.VpWorkspaceService
import java.io.File
import javax.swing.JComponent

class VpScaffoldAction : DumbAwareAction(
    "Vite+: Scaffold App / Library / Generator...",
    "Create a new application, library, or code generator via vp create",
    VpIcons.Action,
) {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        VpScaffoldDialog(project).show()
    }
}

class VpScaffoldDialog(
    private val project: Project,
    initialTemplate: String = "vite:library",
) : DialogWrapper(project, true) {

    private val builtinTemplates = arrayOf(
        "vite:library",
        "vite:application",
        "vite:generator",
        "vite:monorepo",
        "vite",
        "@tanstack/start",
        "vue",
        "svelte",
        "react-router",
        "next-app",
        "nuxt",
    )

    private val templateCombo = ComboBox(builtinTemplates).apply {
        isEditable = true
        selectedItem = initialTemplate
    }

    private val targetDirectoryField = JBTextField().apply {
        text = when (initialTemplate) {
            "vite:application" -> "apps/my-app"
            "vite:generator" -> "tools/my-generator"
            else -> "packages/my-lib"
        }
        emptyText.text = "Relative path inside workspace, e.g. packages/ui or apps/dashboard"
    }

    private val extraTemplateArgsField = JBTextField().apply {
        emptyText.text = "Optional args after `--`, e.g. --template react-ts"
    }

    private val noGitCheck = JBCheckBox("Skip nested git initialization (--no-git)", true)
    private val nonInteractiveCheck = JBCheckBox("Run non-interactively (--no-interactive)", true)

    init {
        title = "Scaffold with Vite+ (vp create)"
        setOKButtonText("Create")
        templateCombo.addActionListener {
            val tpl = templateCombo.editor.item?.toString().orEmpty()
            if (targetDirectoryField.text.startsWith("packages/my-") ||
                targetDirectoryField.text.startsWith("apps/my-") ||
                targetDirectoryField.text.startsWith("tools/my-")
            ) {
                targetDirectoryField.text = when (tpl) {
                    "vite:application" -> "apps/my-app"
                    "vite:generator" -> "tools/my-generator"
                    else -> "packages/my-lib"
                }
            }
        }
        init()
    }

    override fun createCenterPanel(): JComponent = panel {
        row("Template:") {
            cell(templateCombo)
                .comment("Choose a Vite+ built-in template or type any npm / github:owner/repo template")
                .align(AlignX.FILL)
        }
        row("Target Directory:") {
            cell(targetDirectoryField)
                .comment("Must be a relative path from workspace root (vp create rejects absolute paths)")
                .align(AlignX.FILL)
        }
        row("Template Options:") {
            cell(extraTemplateArgsField).align(AlignX.FILL)
        }
        row {
            cell(nonInteractiveCheck)
            cell(noGitCheck)
        }
    }

    override fun doValidate(): ValidationInfo? {
        val tpl = templateCombo.editor.item?.toString()?.trim().orEmpty()
        if (tpl.isEmpty()) {
            return ValidationInfo("Template name cannot be empty.", templateCombo)
        }
        val relDir = targetDirectoryField.text.trim()
        if (relDir.isEmpty()) {
            return ValidationInfo("Target directory is required.", targetDirectoryField)
        }
        if (File(relDir).isAbsolute || relDir.startsWith("/") || relDir.startsWith("\\") || relDir.contains("..")) {
            return ValidationInfo(
                "Target directory must be a clean relative path inside the workspace (e.g. packages/ui).",
                targetDirectoryField,
            )
        }
        return null
    }

    override fun doOKAction() {
        val tpl = templateCombo.editor.item?.toString()?.trim().orEmpty()
        val relDir = targetDirectoryField.text.trim().replace('\\', '/').trimStart('/')
        val extraArgs = extraTemplateArgsField.text.trim()

        val argsBuilder = mutableListOf("create", tpl, "--directory", relDir)
        if (nonInteractiveCheck.isSelected) argsBuilder.add("--no-interactive")
        if (noGitCheck.isSelected) argsBuilder.add("--no-git")
        if (extraArgs.isNotEmpty()) argsBuilder.add("--")

        // Quote our own args; extraArgs is raw user text and is parsed as a command line later.
        val runSettings = VpRunSettings(
            subcommand = VpSubcommand.CUSTOM,
            taskSpecifier = (ParametersListUtil.join(argsBuilder) + " " + extraArgs).trim(),
        )
        if (!VpTrust.ensureTrusted(project)) return
        val runnerSettings = VpTaskExecutionManager.getInstance(project).getOrCreateConfiguration(runSettings)

        // Refresh the workspace once this scaffold run ends. Public ExecutionListener, one-shot connection.
        val connection = project.messageBus.connect(VpWorkspaceService.getInstance(project))
        connection.subscribe(ExecutionManager.EXECUTION_TOPIC, object : ExecutionListener {
            override fun processTerminated(
                executorId: String,
                env: ExecutionEnvironment,
                handler: ProcessHandler,
                exitCode: Int,
            ) {
                if (env.runnerAndConfigurationSettings !== runnerSettings) return
                connection.disconnect()
                VpExecutable.resolveWorkspaceRoot(project)?.let { wsRoot ->
                    LocalFileSystem.getInstance().refreshIoFiles(listOf(File(wsRoot, relDir)), true, true, null)
                }
                VpWorkspaceService.getInstance(project).refreshWorkspace()
            }

            override fun processNotStarted(executorId: String, env: ExecutionEnvironment) {
                if (env.runnerAndConfigurationSettings === runnerSettings) connection.disconnect()
            }
        })
        ProgramRunnerUtil.executeConfiguration(runnerSettings, DefaultRunExecutor.getRunExecutorInstance())
        super.doOKAction()
    }
}
