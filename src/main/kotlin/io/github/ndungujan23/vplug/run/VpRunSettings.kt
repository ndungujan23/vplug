package io.github.ndungujan23.vplug.run

import com.intellij.execution.configuration.EnvironmentVariablesData
import com.intellij.util.execution.ParametersListUtil
import io.github.ndungujan23.vplug.settings.VpCacheMode

enum class VpSubcommand(val cliName: String, val displayName: String) {
    RUN("run", "run — Run monorepo / package task"),
    CHECK("check", "check — Format, lint & type-check"),
    TEST("test", "test — Run Vitest suite"),
    DEV("dev", "dev — Start Vite dev server"),
    BUILD("build", "build — Build for production (Rolldown)"),
    PACK("pack", "pack — Bundle library (tsdown)"),
    CACHE_CLEAN("cache clean", "cache clean — Clear Vite+ task cache"),
    MIGRATE("migrate", "migrate — Migrate project to Vite+"),
    CUSTOM("", "custom — Raw vp arguments"),
}

data class VpRunSettings(
    var subcommand: VpSubcommand = VpSubcommand.RUN,
    var taskSpecifier: String = "",
    var recursive: Boolean = false,
    var transitive: Boolean = false,
    var filter: String = "",
    var cacheMode: VpCacheMode = VpCacheMode.DEFAULT,
    var parallel: Boolean = false,
    var workingDirectory: String = "",
    var additionalArguments: String = "",
    var environmentVariables: EnvironmentVariablesData = EnvironmentVariablesData.DEFAULT,
) {
    /**
     * Builds the exact CLI parameter list for `vp`.
     * IMPORTANT: `vp run` requires `[OPTIONS]` BEFORE `[TASK_SPECIFIER]`, otherwise flags
     * after `[TASK_SPECIFIER]` are forwarded as `[ADDITIONAL_ARGS]...` to the underlying script!
     */
    fun toCliParameters(fallbackCacheMode: VpCacheMode = VpCacheMode.DEFAULT): List<String> {
        val params = mutableListOf<String>()
        val extraArgs = ParametersListUtil.parse(additionalArguments)

        when (subcommand) {
            VpSubcommand.RUN -> {
                params.add("run")
                if (recursive) params.add("-r")
                if (transitive) params.add("-t")
                if (filter.isNotBlank()) {
                    params.add("--filter")
                    params.add(filter.trim())
                }
                val effectiveCache = if (cacheMode != VpCacheMode.DEFAULT) cacheMode else fallbackCacheMode
                effectiveCache.cliFlag?.let { params.add(it) }
                if (parallel) params.add("--parallel")
                if (taskSpecifier.isNotBlank()) {
                    params.add(taskSpecifier.trim())
                }
                params.addAll(extraArgs)
            }
            VpSubcommand.CACHE_CLEAN -> {
                params.add("cache")
                params.add("clean")
                params.addAll(extraArgs)
            }
            VpSubcommand.CUSTOM -> {
                if (taskSpecifier.isNotBlank()) {
                    params.addAll(ParametersListUtil.parse(taskSpecifier))
                }
                params.addAll(extraArgs)
            }
            else -> {
                params.add(subcommand.cliName)
                if (taskSpecifier.isNotBlank()) {
                    params.addAll(ParametersListUtil.parse(taskSpecifier))
                }
                params.addAll(extraArgs)
            }
        }
        return params
    }

    fun suggestedConfigurationName(): String {
        return when (subcommand) {
            VpSubcommand.RUN -> {
                val prefix = buildString {
                    append("vp run")
                    if (recursive) append(" -r")
                    if (transitive) append(" -t")
                    if (filter.isNotBlank()) append(" -F ${filter.trim()}")
                }
                if (taskSpecifier.isNotBlank()) "$prefix ${taskSpecifier.trim()}" else prefix
            }
            VpSubcommand.CACHE_CLEAN -> "vp cache clean"
            VpSubcommand.CUSTOM -> {
                val body = listOf(taskSpecifier.trim(), additionalArguments.trim())
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
                if (body.isNotEmpty()) "vp $body" else "vp"
            }
            else -> {
                val suffix = listOf(taskSpecifier.trim(), additionalArguments.trim())
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
                if (suffix.isNotEmpty()) "vp ${subcommand.cliName} $suffix" else "vp ${subcommand.cliName}"
            }
        }
    }
}
