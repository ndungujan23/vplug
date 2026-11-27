package io.github.ndungujan23.vplug.listeners

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import io.github.ndungujan23.vplug.services.VpWorkspaceService

class VpProjectStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        VpWorkspaceService.getInstance(project).refreshWorkspace()
    }
}
