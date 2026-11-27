package io.github.ndungujan23.vplug.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

@Serializable
data class VpTaskGraph(
    val version: Int = 1,
    val workspaceRoot: String,
    val packages: Map<String, VpPackage> = emptyMap(),
    val tasks: Map<String, VpTask> = emptyMap(),
) {
    /** Copies each package's name onto its tasks so [VpTask.specifier] is runnable. */
    fun withPackageNames(): VpTaskGraph = copy(
        tasks = tasks.mapValues { (_, task) -> task.copy(packageName = packages[task.packagePath]?.name) },
    )

    fun packageDisplayName(packagePath: String): String {
        val name = packages[packagePath]?.name
        return when {
            !name.isNullOrBlank() -> name
            packagePath == "." -> "root"
            else -> packagePath
        }
    }

    fun tasksForPackage(packagePath: String): List<Pair<String, VpTask>> =
        tasks.entries
            .filter { it.value.packagePath == packagePath }
            .sortedBy { it.value.name }
            .map { it.key to it.value }

    fun uniqueTaskNames(): List<String> =
        tasks.values.map { it.name }.distinct().sorted()

    fun findPackagePathForFile(workspaceRelativeFilePath: String): String? {
        val normalized = workspaceRelativeFilePath.replace('\\', '/').trimStart('/')
        return packages.keys
            .filter { it != "." }
            .sortedByDescending { it.length }
            .firstOrNull { normalized == it || normalized.startsWith("$it/") }
            ?: if (packages.containsKey(".")) "." else null
    }
}

@Serializable
data class VpPackage(
    val name: String? = null,
    val dependencies: List<String> = emptyList(),
    val devDependencies: List<String> = emptyList(),
    val peerDependencies: List<String> = emptyList(),
) {
    val allWorkspaceDependencies: List<String>
        get() = (dependencies + devDependencies + peerDependencies).distinct().sorted()
}

@Serializable
data class VpTask(
    @SerialName("package") val packagePath: String,
    val name: String,
    val cwd: String? = null,
    val command: JsonElement? = null,
    val dependsOn: List<String> = emptyList(),
    /** Filled in from `packages[packagePath].name` after parsing; not part of the JSON. */
    @Transient val packageName: String? = null,
) {
    val commandDisplay: String
        get() = when (val cmd = command) {
            is JsonPrimitive -> cmd.content
            is JsonArray -> cmd.joinToString(" ") { (it as? JsonPrimitive)?.content ?: it.toString() }
            null -> ""
            else -> cmd.toString()
        }

    /**
     * The specifier `vp run` accepts: `packageName#taskName`, or just `taskName` for the workspace root.
     * Note the JSON task IDs are keyed by *path* (`apps/web#build`), which `vp run` rejects.
     */
    val specifier: String
        get() = taskSpecifier(packagePath, packageName, name)

    companion object {
        fun taskSpecifier(packagePath: String, packageName: String?, taskName: String): String = when {
            packagePath == "." || packagePath.isBlank() -> taskName
            !packageName.isNullOrBlank() -> "$packageName#$taskName"
            // Unnamed package: vp cannot address it by path; best effort so the error names the folder.
            else -> "$packagePath#$taskName"
        }
    }
}

@Serializable
data class VpRunPlan(
    val version: Int = 1,
    val workspaceRoot: String,
    val plan: Map<String, VpPlanTask> = emptyMap(),
)

@Serializable
data class VpPlanTask(
    @SerialName("package") val packagePath: String,
    val name: String,
    val dependsOn: List<String> = emptyList(),
    val steps: List<JsonObject> = emptyList(),
) {
    fun parsedSteps(): List<VpPlanStep> = steps.map { obj -> parseStep(obj) }

    companion object {
        private fun parseStep(obj: JsonObject): VpPlanStep {
            val expandedFrom = obj["expandedFrom"]?.jsonPrimitive?.contentOrNull
            if (expandedFrom != null) {
                val nestedPlanObj = obj["plan"]?.jsonObject ?: JsonObject(emptyMap())
                val nestedTaskIds = nestedPlanObj.keys.toList()
                return VpPlanStep.Nested(expandedFrom = expandedFrom, nestedTaskIds = nestedTaskIds)
            }

            val program = obj["program"]?.jsonPrimitive?.contentOrNull ?: ""
            val args = obj["args"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
            val cwd = obj["cwd"]?.jsonPrimitive?.contentOrNull
            val hook = obj["hook"]?.jsonPrimitive?.contentOrNull
            val cacheObj = obj["cache"]?.jsonObject
            val cacheInfo = cacheObj?.let { parseCache(it) }
            return VpPlanStep.Command(
                program = program,
                args = args,
                cwd = cwd,
                hook = hook,
                cache = cacheInfo,
            )
        }

        private fun parseCache(cacheObj: JsonObject): VpCacheDecision {
            val status = cacheObj["status"]?.jsonPrimitive?.contentOrNull ?: "unknown"
            val baselineObj = cacheObj["baseline"]?.jsonObject
            val durationMs = baselineObj?.get("durationMs")?.jsonPrimitive?.longOrNull
            val message = cacheObj["message"]?.jsonPrimitive?.contentOrNull
            val changesPartial = cacheObj["changesPartial"]?.jsonPrimitive?.booleanOrNull == true
            val changes = cacheObj["changes"]?.jsonArray?.mapNotNull { el ->
                val c = el as? JsonObject ?: return@mapNotNull null
                when (val kind = c["kind"]?.jsonPrimitive?.contentOrNull) {
                    "file" -> "file ${c["change"]?.jsonPrimitive?.contentOrNull ?: "changed"}: ${c["path"]?.jsonPrimitive?.contentOrNull ?: ""}"
                    "env" -> "env ${c["change"]?.jsonPrimitive?.contentOrNull ?: "changed"}: ${c["name"]?.jsonPrimitive?.contentOrNull ?: ""}"
                    "command" -> "command changed"
                    "cwd" -> "cwd changed: ${c["from"]?.jsonPrimitive?.contentOrNull} -> ${c["to"]?.jsonPrimitive?.contentOrNull}"
                    "config" -> "config changed: ${c["setting"]?.jsonPrimitive?.contentOrNull ?: ""}"
                    else -> kind
                }
            } ?: emptyList()
            return VpCacheDecision(
                status = status,
                savedDurationMs = durationMs,
                message = message,
                changes = changes,
                changesPartial = changesPartial,
            )
        }
    }
}

sealed class VpPlanStep {
    data class Command(
        val program: String,
        val args: List<String>,
        val cwd: String?,
        val hook: String?,
        val cache: VpCacheDecision?,
    ) : VpPlanStep() {
        val fullCommand: String
            get() = (listOf(program) + args).joinToString(" ").trim()
    }

    data class Nested(
        val expandedFrom: String,
        val nestedTaskIds: List<String>,
    ) : VpPlanStep()
}

data class VpCacheDecision(
    val status: String,
    val savedDurationMs: Long? = null,
    val message: String? = null,
    val changes: List<String> = emptyList(),
    val changesPartial: Boolean = false,
)

@Serializable
data class VpToolchainGraph(
    val schemaVersion: Int = 1,
    val source: VpToolchainSource? = null,
    val nodes: List<VpToolchainNode> = emptyList(),
    val edges: List<VpToolchainEdge> = emptyList(),
)

@Serializable
data class VpToolchainSource(
    val scope: String? = null,
    val path: String? = null,
    val vitePlusVersion: String? = null,
)

@Serializable
data class VpToolchainNode(
    val id: String,
    val name: String,
    val version: String? = null,
    val revision: String? = null,
    val kind: String = "tool",
    val delivery: List<String> = emptyList(),
    val aliases: List<String> = emptyList(),
) {
    val displayVersion: String
        get() = version ?: revision?.take(8) ?: "bundled"
}

@Serializable
data class VpToolchainEdge(
    val from: String,
    val to: String,
    val relationship: String,
)
