package io.github.ndungujan23.vplug.toolwindow.tree

import com.intellij.ui.TreeSpeedSearch
import com.intellij.ui.treeStructure.SimpleTree
import javax.swing.tree.TreeSelectionModel

class VpTree : SimpleTree() {
    init {
        isRootVisible = true
        showsRootHandles = true
        emptyText.text = "No Vite+ tasks found"
        selectionModel.selectionMode = TreeSelectionModel.SINGLE_TREE_SELECTION
        TreeSpeedSearch.installOn(this, true) { path ->
            path.lastPathComponent?.toString().orEmpty()
        }
    }

    val selectedVpNode: VpSimpleNode?
        get() = selectedNode as? VpSimpleNode
}
