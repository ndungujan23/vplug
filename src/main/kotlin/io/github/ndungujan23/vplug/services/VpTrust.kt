package io.github.ndungujan23.vplug.services

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages

/**
 * The `vp` binary may come from the project itself (`node_modules/.bin/vp`, or a path stored in
 * `.idea/vplug.xml`), so running it executes code the project controls. Nothing runs automatically
 * until the user trusts the project, and explicit runs ask first.
 */
object VpTrust {

    fun isTrusted(project: Project): Boolean =
        ApplicationManager.getApplication().isUnitTestMode || TrustedProjects.isProjectTrusted(project)

    /** Returns true if the project is (now) trusted. Must be called on the EDT. */
    fun ensureTrusted(project: Project): Boolean {
        if (isTrusted(project)) return true
        val answer = Messages.showYesNoDialog(
            project,
            "This project is not trusted. Running Vite+ executes the project's vp binary and task scripts, " +
                "which can run arbitrary code.\n\nTrust this project and continue?",
            "Trust Project to Run Vite+?",
            "Trust and Run",
            Messages.getCancelButton(),
            Messages.getWarningIcon(),
        )
        if (answer != Messages.YES) return false
        TrustedProjects.setProjectTrusted(project, true)
        return true
    }
}
