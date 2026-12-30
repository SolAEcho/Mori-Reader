package com.mori.reader.library

/**
 * 双链查找：按文件名在整个书库里找目标，忽略大小写。
 * 依次尝试：从根目录算的完整路径、当前文件夹、任意位置中层级最浅的一个。
 */
class LinkIndex(paths: Collection<String>) {
    private val byPath = paths.associateBy { it.lowercase() }
    private val byName = paths.groupBy { it.substringAfterLast('/').lowercase() }

    /** [from] 是当前文稿相对书库根目录的路径。 */
    fun find(from: String, target: String): String? {
        val folder = from.substringBeforeLast('/', "")
        val wanted = target.trim().replace('\\', '/')
        if (wanted.startsWith("./") || wanted.startsWith("../")) {
            val path = normalize("$folder/$wanted") ?: return null
            return names(path).firstNotNullOfOrNull { byPath[it] }
        }
        val path = wanted.trim('/')
        if (path.isEmpty()) return null
        return names(path).firstNotNullOfOrNull { name ->
            byPath[name]
                ?: byPath["$folder/$name".trimStart('/').lowercase()]
                ?: byName[name.substringAfterLast('/')].orEmpty()
                    .filter { "/${it.lowercase()}".endsWith("/$name") }
                    .minWithOrNull(compareBy({ p -> p.count { it == '/' } }, { it.length }, { it }))
        }
    }

    private fun names(path: String) = path.lowercase().let { listOf(it, "$it.md", "$it.markdown", "$it.mmd", "$it.mermaid") }

    private fun normalize(path: String): String? {
        val parts = ArrayDeque<String>()
        for (part in path.split('/')) when (part) {
            "", "." -> Unit
            ".." -> parts.removeLastOrNull() ?: return null
            else -> parts += part
        }
        return parts.joinToString("/")
    }
}
