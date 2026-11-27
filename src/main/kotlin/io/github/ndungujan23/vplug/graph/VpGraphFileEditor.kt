package io.github.ndungujan23.vplug.graph

import com.intellij.diff.util.FileEditorBase
import com.intellij.openapi.application.EDT
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorPolicy
import com.intellij.openapi.fileEditor.FileEditorProvider
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.JBColor
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.components.JBList
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefBrowserBase
import com.intellij.ui.jcef.JBCefJSQuery
import io.github.ndungujan23.vplug.actions.VpDryRunInspectorService
import io.github.ndungujan23.vplug.cli.VpJsonParser
import io.github.ndungujan23.vplug.models.VpTaskGraph
import io.github.ndungujan23.vplug.run.VpTaskExecutionManager
import io.github.ndungujan23.vplug.services.VpCoroutineScopeService
import io.github.ndungujan23.vplug.services.VpWorkspaceService
import io.github.ndungujan23.vplug.services.VpWorkspaceState
import java.awt.BorderLayout
import java.io.File
import javax.swing.JComponent
import javax.swing.JPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class VpGraphFileEditorProvider : FileEditorProvider, DumbAware {
    override fun accept(project: Project, file: VirtualFile): Boolean = file is VpGraphVirtualFile
    override fun createEditor(project: Project, file: VirtualFile): FileEditor =
        VpGraphFileEditor(project, file as VpGraphVirtualFile)
    override fun getEditorTypeId(): String = "io.github.ndungujan23.vplug.graph.editor"
    override fun getPolicy(): FileEditorPolicy = FileEditorPolicy.HIDE_DEFAULT_EDITOR
}

class VpGraphFileEditor(
    private val project: Project,
    private val graphFile: VpGraphVirtualFile,
) : FileEditorBase() {

    private val rootPanel = JPanel(BorderLayout())
    private var browser: JBCefBrowser? = null
    private var jsQuery: JBCefJSQuery? = null
    private var stateJob: Job? = null
    private var renderedKey: Pair<VpTaskGraph, String?>? = null

    init {
        if (JBCefApp.isSupported()) {
            val cefBrowser = JBCefBrowser()
            val query = JBCefJSQuery.create(cefBrowser as JBCefBrowserBase)
            query.addHandler { rawJson ->
                handleJsBridgeMessage(rawJson)
                null
            }
            Disposer.register(this, query)
            Disposer.register(this, cefBrowser)
            browser = cefBrowser
            jsQuery = query
            rootPanel.add(cefBrowser.component, BorderLayout.CENTER)
        }

        val scope = VpCoroutineScopeService.getInstance(project).cs
        stateJob = scope.launch {
            VpWorkspaceService.getInstance(project).state.collect { state ->
                withContext(Dispatchers.EDT) {
                    if (state is VpWorkspaceState.Ready) {
                        renderGraph(state.taskGraph)
                    } else if (browser == null) {
                        rootPanel.removeAll()
                        rootPanel.add(panel {
                            row { text("<h3>Waiting for Vite+ Workspace Graph...</h3>") }
                        }, BorderLayout.CENTER)
                        rootPanel.revalidate()
                    }
                }
            }
        }
    }

    fun updateFocus(focusPackage: String?) {
        graphFile.focusPackage = focusPackage
        VpWorkspaceService.getInstance(project).latestTaskGraph?.let { renderGraph(it) }
    }

    private fun renderGraph(taskGraph: VpTaskGraph) {
        // Reloading the page resets zoom/pan, so skip it when nothing visible changed.
        val key = taskGraph to graphFile.focusPackage
        if (key == renderedKey) return
        renderedKey = key
        val cef = browser
        val query = jsQuery
        if (cef != null && query != null) {
            val html = VpGraphHtmlRenderer.renderHtml(
                graph = taskGraph,
                focusPackage = graphFile.focusPackage,
                isDark = !JBColor.isBright(),
                bridgeJsInjection = query.inject("payload"),
            )
            cef.loadHTML(html)
        } else {
            // Non-JCEF Swing fallback
            rootPanel.removeAll()
            val entries = taskGraph.packages.entries.map { (path, pkg) ->
                val deps = pkg.allWorkspaceDependencies.joinToString(", ").ifEmpty { "no workspace deps" }
                "${taskGraph.packageDisplayName(path)} ($path) -> [$deps]"
            }
            rootPanel.add(ScrollPaneFactory.createScrollPane(JBList(entries)), BorderLayout.CENTER)
            rootPanel.revalidate()
            rootPanel.repaint()
        }
    }

    private fun handleJsBridgeMessage(rawJson: String) {
        val obj = runCatching { VpJsonParser.json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return
        val type = obj["type"]?.jsonPrimitive?.content ?: return
        VpCoroutineScopeService.getInstance(project).cs.launch {
            withContext(Dispatchers.EDT) {
                when (type) {
                    "openConfig" -> {
                        val pkgPath = obj["packagePath"]?.jsonPrimitive?.content ?: return@withContext
                        val wsRoot = VpWorkspaceService.getInstance(project).latestTaskGraph?.workspaceRoot ?: return@withContext
                        val dir = if (pkgPath == ".") File(wsRoot) else File(wsRoot, pkgPath)
                        val target = listOf("vite.config.ts", "vite.config.js", "package.json")
                            .map { File(dir, it) }
                            .firstOrNull { it.isFile } ?: return@withContext
                        val vf = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(target) ?: return@withContext
                        FileEditorManager.getInstance(project).openFile(vf, true)
                    }
                    "runTask" -> {
                        val spec = obj["specifier"]?.jsonPrimitive?.content ?: return@withContext
                        VpTaskExecutionManager.getInstance(project).executeTask(spec)
                    }
                    "dryRunTask" -> {
                        val spec = obj["specifier"]?.jsonPrimitive?.content ?: return@withContext
                        VpDryRunInspectorService.getInstance(project).inspectAndShow(spec, recursive = false)
                    }
                }
            }
        }
    }

    override fun dispose() {
        stateJob?.cancel()
        super.dispose()
    }

    override fun getComponent(): JComponent = rootPanel
    override fun getPreferredFocusedComponent(): JComponent? = browser?.component ?: rootPanel
    override fun getName(): String = "Vite+ Graph"
    override fun getFile(): VirtualFile = graphFile
}
