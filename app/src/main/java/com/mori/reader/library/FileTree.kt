package com.mori.reader.library

import com.mori.reader.data.DocumentWithState

sealed interface TreeRow {
    val depth: Int

    data class Folder(val path: String, val name: String, val count: Int, val expanded: Boolean, override val depth: Int) : TreeRow
    data class Document(val item: DocumentWithState, override val depth: Int) : TreeRow
}

private class Node(val path: String, val name: String) {
    val folders = LinkedHashMap<String, Node>()
    val documents = mutableListOf<DocumentWithState>()
    var count = 0
}

/** 按原文件夹结构展开成列表：文件夹在前，同级按自然顺序。没有文稿的文件夹不会出现。 */
fun buildTree(documents: List<DocumentWithState>, expanded: Set<String>): List<TreeRow> {
    val root = Node("", "")
    for (item in documents) {
        var node = root.also { it.count++ }
        val folder = item.document.folder
        if (folder.isNotEmpty()) {
            for (name in folder.split('/')) {
                val path = if (node.path.isEmpty()) name else "${node.path}/$name"
                node = node.folders.getOrPut(name) { Node(path, name) }.also { it.count++ }
            }
        }
        node.documents += item
    }
    val rows = mutableListOf<TreeRow>()
    fun visit(node: Node, depth: Int) {
        for (folder in node.folders.values.sortedWith(compareBy(NaturalOrder) { it.name })) {
            val open = folder.path in expanded
            rows += TreeRow.Folder(folder.path, folder.name, folder.count, open, depth)
            if (open) visit(folder, depth + 1)
        }
        node.documents.sortedWith(compareBy(NaturalOrder) { it.document.fileName }).mapTo(rows) { TreeRow.Document(it, depth) }
    }
    visit(root, 0)
    return rows
}

/** 同一文件夹里的下一篇。 */
fun nextInFolder(documents: List<DocumentWithState>, current: DocumentWithState): DocumentWithState? =
    documents.filter { it.document.folder == current.document.folder }
        .sortedWith(compareBy(NaturalOrder) { it.document.fileName })
        .let { list -> list.getOrNull(list.indexOfFirst { it.document.id == current.document.id } + 1) }
