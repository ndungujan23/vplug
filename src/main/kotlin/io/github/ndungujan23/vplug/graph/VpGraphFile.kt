package io.github.ndungujan23.vplug.graph

import com.intellij.openapi.fileTypes.FileType
import com.intellij.testFramework.LightVirtualFile
import io.github.ndungujan23.vplug.VpIcons
import javax.swing.Icon

class VpGraphFileType : FileType {
    override fun getName(): String = "VpGraph"
    override fun getDescription(): String = "Vite+ Monorepo Dependency & Task Graph"
    override fun getDefaultExtension(): String = "vpgraph"
    override fun getIcon(): Icon = VpIcons.FileType
    override fun isBinary(): Boolean = true

    companion object {
        val INSTANCE = VpGraphFileType()
    }
}

class VpGraphVirtualFile(
    name: String = "Vite+ Graph",
    var focusPackage: String? = null,
) : LightVirtualFile(name, VpGraphFileType.INSTANCE, "") {

    init {
        isWritable = false
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VpGraphVirtualFile) return false
        return name == other.name
    }

    override fun hashCode(): Int = name.hashCode()
}
