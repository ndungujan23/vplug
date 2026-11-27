package io.github.ndungujan23.vplug.services

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import kotlinx.coroutines.CoroutineScope

@Service(Service.Level.PROJECT)
class VpCoroutineScopeService(val cs: CoroutineScope) : Disposable {
    override fun dispose() = Unit

    companion object {
        fun getInstance(project: Project): VpCoroutineScopeService =
            project.getService(VpCoroutineScopeService::class.java)
    }
}
