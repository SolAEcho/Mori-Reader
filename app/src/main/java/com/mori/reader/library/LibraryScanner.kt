package com.mori.reader.library

import java.io.File

data class ScannedFile(val path: String, val size: Long, val modifiedAt: Long)

object Formats {
    val core = setOf("md", "markdown", "mmd", "mermaid")
    private val sheets = setOf("csv", "tsv")
    private val extraTexts = sheets + "txt"
    val images = mapOf(
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "webp" to "image/webp",
        "gif" to "image/gif",
        "svg" to "image/svg+xml",
    )

    /** 内容是文字的格式，可以搜索正文。 */
    val texts = core + extraTexts

    /** 能打开的全部格式。 */
    val all = texts + images.keys

    fun extension(name: String) = name.substringAfterLast('.', "").lowercase()
    fun isDiagram(name: String) = extension(name) in setOf("mmd", "mermaid")
    fun isImage(name: String) = extension(name) in images
    fun isSheet(name: String) = extension(name) in sheets
    fun isExtraText(name: String) = extension(name) in extraTexts

    /** 整篇就是一张图，直接用查看器打开，没有百分比进度。 */
    fun isPicture(name: String) = isDiagram(name) || isImage(name)
}

/** 逐个列出书库里的文稿，包括 . 开头的文件夹。 */
class LibraryScanner(
    private val root: File,
    private val skip: Set<String> = DEFAULT_SKIP,
    private val extensions: Set<String> = Formats.all,
) {
    /** 扫描中读不了的文件夹。其中的文稿不能当作已删除。 */
    val unreadable = mutableListOf<String>()

    fun files(): Sequence<ScannedFile> = sequence {
        val rootPath = root.canonicalPath
        val visited = hashSetOf(rootPath)
        val pending = ArrayDeque(listOf(root to ""))
        while (pending.isNotEmpty()) {
            val (dir, prefix) = pending.removeLast()
            val children = dir.listFiles()
            if (children == null) {
                unreadable += prefix
                continue
            }
            for (child in children) {
                val path = prefix + child.name
                if (child.isDirectory) {
                    if (child.name in skip) continue
                    val real = child.canonicalPath
                    // 不跟随指向书库之外的链接，也避免链接成环。
                    if (isInside(rootPath, real) && visited.add(real)) pending += child to "$path/"
                } else if (Formats.extension(child.name) in extensions) {
                    yield(ScannedFile(path, child.length(), child.lastModified()))
                }
            }
        }
    }

    companion object {
        val DEFAULT_SKIP = setOf(".git", ".trash", "node_modules")
    }
}

internal fun isInside(root: String, path: String) = path == root || path.startsWith(root.trimEnd(File.separatorChar) + File.separator)

/** 把相对路径解析成书库内的文件；越界或不存在时返回空。 */
fun resolveInside(root: File, relative: String): File? {
    val file = runCatching { File(root, relative).canonicalFile }.getOrNull() ?: return null
    return file.takeIf { it.isFile && isInside(root.canonicalPath, it.path) }
}
