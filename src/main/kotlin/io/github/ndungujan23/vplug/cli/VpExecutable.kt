package io.github.ndungujan23.vplug.cli

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.SystemInfo
import io.github.ndungujan23.vplug.VplugBundle
import io.github.ndungujan23.vplug.settings.VpProjectSettings
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Paths

object VpExecutable {

    private val VITE_CONFIG_NAMES = listOf(
        "vite.config.ts",
        "vite.config.mts",
        "vite.config.js",
        "vite.config.mjs",
    )

    private val WORKSPACE_MARKER_FILES = listOf(
        "pnpm-workspace.yaml",
        "vite.config.ts",
        "vite.config.mts",
        "vite.config.js",
        "package.json",
    )

    fun resolveWorkspaceRoot(project: Project): String? {
        val basePath = project.basePath ?: return null
        val configured = VpProjectSettings.getInstance(project).workspacePath?.trim()
        if (!configured.isNullOrEmpty()) {
            val candidate = File(configured).let {
                if (it.isAbsolute) it else File(basePath, configured)
            }
            if (candidate.isDirectory) {
                return candidate.canonicalPath
            }
        }
        return File(basePath).takeIf { it.isDirectory }?.canonicalPath
    }

    // A script whose command starts with `vp`, e.g. "build": "vp build".
    private val VP_SCRIPT_REGEX = Regex(""":\s*"vp(\s|")""")
    // An import/require of the vite-plus package, e.g. from 'vite-plus' or "vite-plus/config".
    private val VITE_PLUS_IMPORT_REGEX = Regex("""['"]vite-plus(/[^'"]*)?['"]""")

    /**
     * Checks whether a directory looks like a Vite+ project or monorepo workspace.
     * Deliberately strict: a plain Vite project or pnpm monorepo is not a Vite+ workspace.
     */
    fun isVitePlusWorkspace(workspaceRoot: String): Boolean {
        val rootDir = File(workspaceRoot)
        if (!rootDir.isDirectory) return false

        fun read(name: String): String? =
            File(rootDir, name).takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }

        // 1. vite.config.* imports vite-plus
        if (VITE_CONFIG_NAMES.any { name -> read(name)?.let { VITE_PLUS_IMPORT_REGEX.containsMatchIn(it) } == true }) {
            return true
        }

        // 2. package.json depends on vite-plus or has scripts that invoke vp
        read("package.json")?.let { text ->
            if (text.contains("\"vite-plus\"") || VP_SCRIPT_REGEX.containsMatchIn(text)) return true
        }

        // 3. pnpm-workspace.yaml references vite-plus (e.g. in a catalog)
        return read("pnpm-workspace.yaml")?.contains("vite-plus") == true
    }

    /**
     * Resolves the `vp` executable path across project settings, local node_modules,
     * VP_HOME, ~/.local/share/vite-plus/bin, ~/.vite-plus/bin, and system PATH.
     */
    fun findVpExecutable(
        workspaceRoot: String?,
        customPath: String? = null,
        userHome: String = System.getProperty("user.home") ?: "",
        vpHomeEnv: String? = System.getenv("VP_HOME"),
    ): String? {
        val binaryName = if (SystemInfo.isWindows) "vp.exe" else "vp"
        val cmdName = if (SystemInfo.isWindows) "vp.cmd" else "vp"

        if (!customPath.isNullOrBlank()) {
            val customFile = File(customPath.trim())
            if (customFile.isFile && customFile.canExecute()) {
                return customFile.absolutePath
            }
        }

        val candidates = mutableListOf<File>()

        if (!workspaceRoot.isNullOrBlank()) {
            candidates.add(Paths.get(workspaceRoot, "node_modules", ".bin", cmdName).toFile())
            candidates.add(Paths.get(workspaceRoot, "node_modules", ".bin", binaryName).toFile())
        }

        if (!vpHomeEnv.isNullOrBlank()) {
            candidates.add(Paths.get(vpHomeEnv, "bin", binaryName).toFile())
        }

        if (userHome.isNotBlank()) {
            candidates.add(Paths.get(userHome, ".local", "share", "vite-plus", "bin", binaryName).toFile())
            candidates.add(Paths.get(userHome, ".vite-plus", "bin", binaryName).toFile())
            if (SystemInfo.isWindows) {
                val localAppData = System.getenv("LOCALAPPDATA")
                if (!localAppData.isNullOrBlank()) {
                    candidates.add(Paths.get(localAppData, "vite-plus", "bin", binaryName).toFile())
                }
            }
        }

        for (candidate in candidates) {
            if (candidate.isFile && candidate.canExecute()) {
                return candidate.absolutePath
            }
        }

        return findOnPath(binaryName) ?: findOnPath(cmdName)
    }

    private fun findOnPath(fileName: String): String? {
        val path = System.getenv("PATH") ?: return null
        return path.split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map { File(it, fileName) }
            .firstOrNull { it.isFile && it.canExecute() }
            ?.absolutePath
    }

    fun getVpExecutableOrThrow(project: Project, workspaceRoot: String?): String {
        val customPath = VpProjectSettings.getInstance(project).vpExecutablePath
        return findVpExecutable(workspaceRoot, customPath)
            ?: throw ExecutionException(VplugBundle.message("vp.not.found"))
    }

    /**
     * Builds a GeneralCommandLine for running `vp` with enriched PATH so shimmed
     * node/pnpm/vp binaries work seamlessly even when WebStorm is launched from a GUI desktop launcher.
     */
    fun createCommandLine(
        project: Project,
        workspaceRoot: String,
        arguments: List<String>,
        extraEnv: Map<String, String> = emptyMap(),
        passParentEnvs: Boolean = true,
    ): GeneralCommandLine {
        val vpBinary = getVpExecutableOrThrow(project, workspaceRoot)
        val vpBinDir = File(vpBinary).parentFile?.absolutePath
        val userHome = System.getProperty("user.home").orEmpty()
        val defaultVpBinDir = Paths.get(userHome, ".local", "share", "vite-plus", "bin").toString()
        val localNodeBinDir = Paths.get(workspaceRoot, "node_modules", ".bin").toString()

        val pathEntries = listOfNotNull(
            vpBinDir,
            defaultVpBinDir.takeIf { File(it).isDirectory },
            localNodeBinDir.takeIf { File(it).isDirectory },
            extraEnv["PATH"] ?: System.getenv("PATH"),
        ).distinct()

        val mergedEnv = LinkedHashMap<String, String>()
        mergedEnv.putAll(extraEnv)
        mergedEnv["PATH"] = pathEntries.joinToString(File.pathSeparator)

        return GeneralCommandLine()
            .withExePath(vpBinary)
            .withParameters(arguments)
            .withWorkDirectory(workspaceRoot)
            .withCharset(StandardCharsets.UTF_8)
            .withParentEnvironmentType(
                if (passParentEnvs) GeneralCommandLine.ParentEnvironmentType.CONSOLE
                else GeneralCommandLine.ParentEnvironmentType.NONE
            )
            .withEnvironment(mergedEnv)
    }

    fun isWatchedConfigFile(fileName: String): Boolean {
        return fileName in WORKSPACE_MARKER_FILES || fileName in VITE_CONFIG_NAMES
    }
}
