package io.github.ndungujan23.vplug.settings

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.project.Project
import com.intellij.util.messages.Topic

enum class VpTreeViewMode(val label: String) {
    BY_PACKAGE("By Package"),
    BY_FOLDER("By Folder"),
    BY_TASK("By Task Name"),
}

enum class VpCacheMode(val label: String, val cliFlag: String?) {
    DEFAULT("Vite+ Config Default", null),
    FORCE_CACHE("Force Cache (--cache)", "--cache"),
    NO_CACHE("Disable Cache (--no-cache)", "--no-cache"),
}

data class VpProjectSettingsState(
    var vpExecutablePath: String? = null,
    var workspacePath: String? = null,
    var treeViewMode: VpTreeViewMode = VpTreeViewMode.BY_PACKAGE,
    var defaultCacheMode: VpCacheMode = VpCacheMode.DEFAULT,
    var showToolchainPanel: Boolean = true,
)

fun interface VpSettingsChangeListener {
    fun onSettingsChanged()
}

@Service(Service.Level.PROJECT)
@State(name = "VpProjectSettings", storages = [Storage("vplug.xml")])
class VpProjectSettings(private val project: Project) :
    PersistentStateComponent<VpProjectSettingsState> {

    private var state = VpProjectSettingsState()

    override fun getState(): VpProjectSettingsState = state

    override fun loadState(state: VpProjectSettingsState) {
        this.state = state
    }

    var vpExecutablePath: String?
        get() = state.vpExecutablePath
        set(value) {
            state.vpExecutablePath = value?.trim()?.takeIf { it.isNotEmpty() }
        }

    var workspacePath: String?
        get() = state.workspacePath
        set(value) {
            state.workspacePath = value?.trim()?.takeIf { it.isNotEmpty() }
        }

    var treeViewMode: VpTreeViewMode
        get() = state.treeViewMode
        set(value) {
            state.treeViewMode = value
        }

    var defaultCacheMode: VpCacheMode
        get() = state.defaultCacheMode
        set(value) {
            state.defaultCacheMode = value
        }

    var showToolchainPanel: Boolean
        get() = state.showToolchainPanel
        set(value) {
            state.showToolchainPanel = value
        }

    fun notifySettingsChanged() {
        if (!project.isDisposed) {
            project.messageBus.syncPublisher(SETTINGS_CHANGED_TOPIC).onSettingsChanged()
        }
    }

    companion object {
        val SETTINGS_CHANGED_TOPIC: Topic<VpSettingsChangeListener> =
            Topic.create("Vite+ Settings Changed", VpSettingsChangeListener::class.java)

        fun getInstance(project: Project): VpProjectSettings =
            project.getService(VpProjectSettings::class.java)
    }
}
