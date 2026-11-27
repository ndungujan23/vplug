package io.github.ndungujan23.vplug.psi

import com.intellij.json.JsonElementTypes
import com.intellij.json.psi.JsonFile
import com.intellij.json.psi.JsonObject
import com.intellij.json.psi.JsonProperty
import com.intellij.json.psi.JsonStringLiteral
import com.intellij.lang.javascript.psi.JSFile
import com.intellij.lang.javascript.psi.JSObjectLiteralExpression
import com.intellij.lang.javascript.psi.JSProperty
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.elementType
import io.github.ndungujan23.vplug.cli.VpExecutable
import io.github.ndungujan23.vplug.models.VpTask
import io.github.ndungujan23.vplug.services.VpWorkspaceService
import java.io.File

data class DetectedVpTask(
    val packagePath: String,
    val packageName: String?,
    val taskName: String,
    val sourceKind: String,
) {
    val specifier: String
        get() = VpTask.taskSpecifier(packagePath, packageName, taskName)
}

object VpPsiTaskDetector {

    private val VITE_CONFIG_FILES = setOf(
        "vite.config.ts",
        "vite.config.mts",
        "vite.config.js",
        "vite.config.mjs",
    )

    /**
     * Strict leaf-only detector for `RunLineMarkerContributor` (JetBrains requires line markers on leaf tokens only).
     */
    fun detectTaskOnLeaf(leaf: PsiElement): DetectedVpTask? {
        if (leaf.firstChild != null) return null
        val file = leaf.containingFile ?: return null
        return when {
            file is JsonFile && file.name == "package.json" -> detectPackageJsonScriptOnLeaf(leaf, file)
            file is JSFile && file.name in VITE_CONFIG_FILES -> detectViteConfigTaskOnLeaf(leaf, file)
            else -> null
        }
    }

    /**
     * Context detector for `LazyRunConfigurationProducer` (accepts leaf or enclosing property).
     */
    fun detectTaskFromContext(element: PsiElement): DetectedVpTask? {
        detectTaskOnLeaf(element)?.let { return it }
        val file = element.containingFile ?: return null

        if (file is JsonFile && file.name == "package.json") {
            val prop = PsiTreeUtil.getParentOfType(element, JsonProperty::class.java, false) ?: return null
            val firstLeaf = PsiTreeUtil.getDeepestFirst(prop.nameElement)
            return detectPackageJsonScriptOnLeaf(firstLeaf, file)
        }

        if (file is JSFile && file.name in VITE_CONFIG_FILES) {
            val prop = PsiTreeUtil.getParentOfType(element, JSProperty::class.java, false) ?: return null
            val nameId = prop.nameIdentifier ?: return null
            val firstLeaf = PsiTreeUtil.getDeepestFirst(nameId)
            return detectViteConfigTaskOnLeaf(firstLeaf, file)
        }

        return null
    }

    private fun detectPackageJsonScriptOnLeaf(leaf: PsiElement, file: JsonFile): DetectedVpTask? {
        if (leaf.elementType != JsonElementTypes.DOUBLE_QUOTED_STRING) return null
        val stringLiteral = leaf.parent as? JsonStringLiteral ?: return null
        val scriptProp = stringLiteral.parent as? JsonProperty ?: return null
        if (scriptProp.nameElement !== stringLiteral) return null

        val scriptsObj = scriptProp.parent as? JsonObject ?: return null
        val scriptsContainerProp = scriptsObj.parent as? JsonProperty ?: return null
        if (scriptsContainerProp.name != "scripts") return null

        val rootObj = scriptsContainerProp.parent as? JsonObject ?: return null
        if (rootObj.parent !is JsonFile) return null

        val taskName = scriptProp.name
        if (taskName.isBlank()) return null

        val pkgPath = resolveWorkspacePackagePath(file) ?: return null
        val pkgName = graphPackageName(file, pkgPath) ?: jsonNameProperty(rootObj)
        return DetectedVpTask(packagePath = pkgPath, packageName = pkgName, taskName = taskName, sourceKind = "package.json")
    }

    private fun detectViteConfigTaskOnLeaf(leaf: PsiElement, file: JSFile): DetectedVpTask? {
        val jsProp = PsiTreeUtil.getParentOfType(leaf, JSProperty::class.java, false) ?: return null
        val nameId = jsProp.nameIdentifier ?: return null
        if (PsiTreeUtil.getDeepestFirst(nameId) !== leaf) return null

        val tasksObj = jsProp.parent as? JSObjectLiteralExpression ?: return null
        val tasksProp = tasksObj.parent as? JSProperty ?: return null
        if (tasksProp.name != "tasks") return null

        val runObj = tasksProp.parent as? JSObjectLiteralExpression ?: return null
        val runProp = runObj.parent as? JSProperty ?: return null
        if (runProp.name != "run") return null

        val taskName = jsProp.name ?: return null
        if (taskName.isBlank()) return null

        val pkgPath = resolveWorkspacePackagePath(file) ?: return null
        val pkgName = graphPackageName(file, pkgPath) ?: siblingPackageJsonName(file)
        return DetectedVpTask(packagePath = pkgPath, packageName = pkgName, taskName = taskName, sourceKind = file.name)
    }

    private fun graphPackageName(file: PsiFile, packagePath: String): String? =
        VpWorkspaceService.getInstance(file.project).latestTaskGraph?.packages?.get(packagePath)?.name

    private fun jsonNameProperty(rootObj: JsonObject): String? =
        (rootObj.findProperty("name")?.value as? JsonStringLiteral)?.value?.takeIf { it.isNotBlank() }

    /** Fallback before the graph has loaded: the `name` of the package.json next to vite.config.*. */
    private fun siblingPackageJsonName(file: PsiFile): String? {
        val pkgJson = file.virtualFile?.parent?.findChild("package.json") ?: return null
        val jsonFile = PsiManager.getInstance(file.project).findFile(pkgJson) as? JsonFile ?: return null
        val rootObj = jsonFile.topLevelValue as? JsonObject ?: return null
        return jsonNameProperty(rootObj)
    }

    private fun resolveWorkspacePackagePath(psiFile: PsiFile): String? {
        val project = psiFile.project
        val vFile = psiFile.virtualFile ?: return null
        val wsService = VpWorkspaceService.getInstance(project)
        val cachedGraph = wsService.latestTaskGraph

        val workspaceRoot = cachedGraph?.workspaceRoot
            ?: VpExecutable.resolveWorkspaceRoot(project)?.takeIf { VpExecutable.isVitePlusWorkspace(it) }
            ?: return null

        val rootPath = File(workspaceRoot).canonicalPath.replace('\\', '/').trimEnd('/')
        val dirPath = File(vFile.parent?.path ?: return null).canonicalPath.replace('\\', '/').trimEnd('/')

        if (dirPath == rootPath) return "."
        if (!dirPath.startsWith("$rootPath/")) return null

        val relDir = dirPath.removePrefix("$rootPath/")
        if (relDir.split('/').contains("node_modules")) return null
        // Only real workspace packages get run icons; a nested package.json must not map to its parent.
        if (cachedGraph != null) {
            return relDir.takeIf { cachedGraph.packages.containsKey(it) }
        }
        return relDir
    }
}
