package io.github.ndungujan23.vplug.run

import com.intellij.execution.lineMarker.ExecutorAction
import com.intellij.execution.lineMarker.RunLineMarkerContributor
import com.intellij.icons.AllIcons
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.github.ndungujan23.vplug.psi.VpPsiTaskDetector

class VpJsonRunLineMarkerContributor : RunLineMarkerContributor() {
    override fun getInfo(element: PsiElement): Info? {
        val detected = VpPsiTaskDetector.detectTaskOnLeaf(element) ?: return null
        return Info(
            AllIcons.RunConfigurations.TestState.Run,
            ExecutorAction.getActions(0),
        ) { "Run 'vp run ${detected.specifier}'" }
    }

    override fun producesAllPossibleConfigurations(file: PsiFile): Boolean = false
}

class VpJsRunLineMarkerContributor : RunLineMarkerContributor() {
    override fun getInfo(element: PsiElement): Info? {
        val detected = VpPsiTaskDetector.detectTaskOnLeaf(element) ?: return null
        return Info(
            AllIcons.RunConfigurations.TestState.Run,
            ExecutorAction.getActions(0),
        ) { "Run Vite+ task 'vp run ${detected.specifier}'" }
    }

    override fun producesAllPossibleConfigurations(file: PsiFile): Boolean = false
}
