package io.github.ndungujan23.vplug.services

import com.intellij.execution.util.ExecUtil
import com.intellij.ide.trustedProjects.TrustedProjectsListener
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import io.github.ndungujan23.vplug.cli.VpExecutable
import io.github.ndungujan23.vplug.cli.VpJsonParser
import io.github.ndungujan23.vplug.models.VpRunPlan
import io.github.ndungujan23.vplug.models.VpTaskGraph
import io.github.ndungujan23.vplug.models.VpToolchainGraph
import io.github.ndungujan23.vplug.settings.VpProjectSettings
import io.github.ndungujan23.vplug.settings.VpSettingsChangeListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

sealed class VpWorkspaceState {
    data object Loading : VpWorkspaceState()
    data object Untrusted : VpWorkspaceState()
    data class NoVpBinary(val workspaceRoot: String?) : VpWorkspaceState()
    data class NotVitePlusWorkspace(val workspaceRoot: String) : VpWorkspaceState()
    data class Error(val workspaceRoot: String, val message: String) : VpWorkspaceState()
    data class Ready(
        val workspaceRoot: String,
        val vpBinaryPath: String,
        val taskGraph: VpTaskGraph,
        val toolchain: VpToolchainGraph?,
    ) : VpWorkspaceState()
}

@Service(Service.Level.PROJECT)
class VpWorkspaceService(private val project: Project) : Disposable {

    private val logger = thisLogger()
    private val scope = VpCoroutineScopeService.getInstance(project).cs

    private val _state = MutableStateFlow<VpWorkspaceState>(VpWorkspaceState.Loading)
    val state: StateFlow<VpWorkspaceState> = _state.asStateFlow()

    @Volatile
    var latestTaskGraph: VpTaskGraph? = null
        private set

    @Volatile
    var latestToolchain: VpToolchainGraph? = null
        private set

    private val jobLock = Any()
    private var debounceJob: Job? = null
    private var refreshJob: Job? = null

    init {
        val connection = project.messageBus.connect(this)
        connection.subscribe(
            VirtualFileManager.VFS_CHANGES,
            object : BulkFileListener {
                override fun after(events: List<VFileEvent>) {
                    val relevant = events.any { event ->
                        val name = event.file?.name ?: event.path.substringAfterLast('/')
                        VpExecutable.isWatchedConfigFile(name) && !event.path.contains("/node_modules/")
                    }
                    if (relevant) scheduleDebouncedRefresh()
                }
            },
        )
        connection.subscribe(
            VpProjectSettings.SETTINGS_CHANGED_TOPIC,
            VpSettingsChangeListener { refreshWorkspace() },
        )
        ApplicationManager.getApplication().messageBus.connect(this).subscribe(
            TrustedProjectsListener.TOPIC,
            object : TrustedProjectsListener {
                override fun onProjectTrusted(project: Project) {
                    if (project == this@VpWorkspaceService.project) refreshWorkspace()
                }
            },
        )
    }

    private fun scheduleDebouncedRefresh() {
        synchronized(jobLock) {
            debounceJob?.cancel()
            debounceJob = scope.launch {
                delay(500)
                refreshWorkspace()
            }
        }
    }

    /** Reloads the graph. A newer refresh cancels an in-flight one so stale results never win. */
    fun refreshWorkspace() {
        if (project.isDisposed) return
        synchronized(jobLock) {
            refreshJob?.cancel()
            refreshJob = scope.launch {
                if (!VpTrust.isTrusted(project)) {
                    publish(VpWorkspaceState.Untrusted)
                    return@launch
                }
                _state.value = VpWorkspaceState.Loading
                val nextState = withContext(Dispatchers.IO) {
                    runInterruptible { computeWorkspaceState() }
                }
                publish(nextState)
            }
        }
    }

    private fun publish(nextState: VpWorkspaceState) {
        if (nextState is VpWorkspaceState.Ready) {
            latestTaskGraph = nextState.taskGraph
            latestToolchain = nextState.toolchain
        } else {
            latestTaskGraph = null
            latestToolchain = null
        }
        _state.value = nextState
    }

    private fun computeWorkspaceState(): VpWorkspaceState {
        val workspaceRoot = VpExecutable.resolveWorkspaceRoot(project)
            ?: return VpWorkspaceState.NoVpBinary(null)

        val customVp = VpProjectSettings.getInstance(project).vpExecutablePath
        val vpBinary = VpExecutable.findVpExecutable(workspaceRoot, customVp)
            ?: return VpWorkspaceState.NoVpBinary(workspaceRoot)

        val looksLikeVitePlus = VpExecutable.isVitePlusWorkspace(workspaceRoot)

        return try {
            val graphCmd = VpExecutable.createCommandLine(
                project = project,
                workspaceRoot = workspaceRoot,
                arguments = listOf("run", "--json"),
            )
            val graphOutput = ExecUtil.execAndGetOutput(graphCmd, 20_000)
            val combinedGraphText = graphOutput.stdout.ifBlank { graphOutput.stderr }

            if (graphOutput.exitCode != 0 && !combinedGraphText.contains('{')) {
                if (!looksLikeVitePlus) {
                    return VpWorkspaceState.NotVitePlusWorkspace(workspaceRoot)
                }
                val errMsg = (graphOutput.stderr + "\n" + graphOutput.stdout).trim()
                return VpWorkspaceState.Error(workspaceRoot, errMsg.ifBlank { "vp run --json exited with ${graphOutput.exitCode}" })
            }

            val taskGraph = VpJsonParser.parseTaskGraph(combinedGraphText)
            if (!looksLikeVitePlus && taskGraph.packages.size <= 1 && taskGraph.tasks.isEmpty()) {
                return VpWorkspaceState.NotVitePlusWorkspace(workspaceRoot)
            }

            val toolchain = runCatching {
                val tcCmd = VpExecutable.createCommandLine(
                    project = project,
                    workspaceRoot = workspaceRoot,
                    arguments = listOf("toolchain", "--json"),
                )
                val tcOut = ExecUtil.execAndGetOutput(tcCmd, 15_000)
                VpJsonParser.parseToolchainGraph(tcOut.stdout.ifBlank { tcOut.stderr })
            }.onFailure {
                logger.debug("vp toolchain --json failed", it)
            }.getOrNull()

            VpWorkspaceState.Ready(
                workspaceRoot = workspaceRoot,
                vpBinaryPath = vpBinary,
                taskGraph = taskGraph,
                toolchain = toolchain,
            )
        } catch (e: Exception) {
            logger.warn("Failed to load Vite+ workspace graph", e)
            if (!looksLikeVitePlus) {
                VpWorkspaceState.NotVitePlusWorkspace(workspaceRoot)
            } else {
                VpWorkspaceState.Error(workspaceRoot, e.message ?: e.toString())
            }
        }
    }

    /**
     * Runs `vp run --dry-run --json -v ...` for the given options/specifier to inspect
     * topological execution order and step-level cache status.
     */
    suspend fun fetchDryRunPlan(
        taskSpecifier: String,
        recursive: Boolean = false,
        transitive: Boolean = false,
        filter: String? = null,
    ): Result<VpRunPlan> = withContext(Dispatchers.IO) {
        runCatching {
            check(VpTrust.isTrusted(project)) { "Trust this project to inspect Vite+ task plans." }
            val workspaceRoot = VpExecutable.resolveWorkspaceRoot(project)
                ?: error("No workspace root found")
            val args = mutableListOf("run", "--dry-run", "--json", "-v")
            if (recursive) args.add("-r")
            if (transitive) args.add("-t")
            if (!filter.isNullOrBlank()) {
                args.add("--filter")
                args.add(filter.trim())
            }
            if (taskSpecifier.isNotBlank()) {
                args.add(taskSpecifier.trim())
            }
            val cmd = VpExecutable.createCommandLine(project, workspaceRoot, args)
            val output = ExecUtil.execAndGetOutput(cmd, 25_000)
            val raw = output.stdout.ifBlank { output.stderr }
            if (output.exitCode != 0 && !raw.contains('{')) {
                error((output.stderr + "\n" + output.stdout).trim().ifBlank { "Dry-run failed with exit code ${output.exitCode}" })
            }
            VpJsonParser.parseRunPlan(raw)
        }
    }

    override fun dispose() {
        synchronized(jobLock) {
            debounceJob?.cancel()
            refreshJob?.cancel()
        }
    }

    companion object {
        fun getInstance(project: Project): VpWorkspaceService =
            project.getService(VpWorkspaceService::class.java)
    }
}
