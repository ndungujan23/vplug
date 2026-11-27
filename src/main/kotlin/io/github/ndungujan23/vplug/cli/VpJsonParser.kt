package io.github.ndungujan23.vplug.cli

import io.github.ndungujan23.vplug.models.VpRunPlan
import io.github.ndungujan23.vplug.models.VpTaskGraph
import io.github.ndungujan23.vplug.models.VpToolchainGraph
import kotlinx.serialization.json.Json

object VpJsonParser {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Extracts the top-level JSON object from CLI output that may contain
     * Vite+ banner lines, ANSI escape codes, or warning lines before/after the JSON block.
     */
    fun extractJsonObject(rawOutput: String): String {
        val stripped = stripAnsi(rawOutput)
        val firstBrace = stripped.indexOf('{')
        val lastBrace = stripped.lastIndexOf('}')
        if (firstBrace < 0 || lastBrace <= firstBrace) {
            throw IllegalArgumentException(
                "No JSON object found in Vite+ CLI output: ${stripped.take(300)}"
            )
        }
        return stripped.substring(firstBrace, lastBrace + 1)
    }

    fun parseTaskGraph(rawOutput: String): VpTaskGraph {
        val payload = extractJsonObject(rawOutput)
        return json.decodeFromString<VpTaskGraph>(payload).withPackageNames()
    }

    fun parseRunPlan(rawOutput: String): VpRunPlan {
        val payload = extractJsonObject(rawOutput)
        return json.decodeFromString<VpRunPlan>(payload)
    }

    fun parseToolchainGraph(rawOutput: String): VpToolchainGraph {
        val payload = extractJsonObject(rawOutput)
        return json.decodeFromString<VpToolchainGraph>(payload)
    }

    private val ansiRegex = Regex("\u001B\\[[;\\d]*[ -/]*[@-~]")

    fun stripAnsi(input: String): String = ansiRegex.replace(input, "")
}
