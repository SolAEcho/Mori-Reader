package com.mori.reader

import com.mori.reader.data.DocumentEntity
import com.mori.reader.data.DocumentWithState
import com.mori.reader.data.AppSettings
import com.mori.reader.library.Formats
import com.mori.reader.library.LibraryScanner
import com.mori.reader.library.LinkIndex
import com.mori.reader.library.NaturalOrder
import com.mori.reader.library.ScannedFile
import com.mori.reader.library.TreeRow
import com.mori.reader.library.buildTree
import com.mori.reader.library.diffLibrary
import com.mori.reader.library.neighbours
import com.mori.reader.library.resolveInside
import com.mori.reader.reading.decodeText
import com.mori.reader.reading.looseFileName
import com.mori.reader.search.TextHit
import com.mori.reader.search.search
import com.mori.reader.search.searchText
import com.mori.reader.search.termsOf
import com.mori.reader.settings.parseFolders
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.Charset

class LibraryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun file(path: String, text: String = path) =
        temp.root.resolve(path).apply { parentFile!!.mkdirs(); writeText(text) }

    private fun doc(id: Long, path: String, hash: String? = null, size: Long = 10, missing: Long? = null) =
        DocumentEntity(id, 1, path, size, 5, hash, missing)

    private fun scan(path: String, size: Long = 10) = ScannedFile(path, size, 5)

    @Test
    fun 自然排序() {
        val sorted = listOf("第10章", "第2章", "第1章", "a10", "a9", "a09").sortedWith(NaturalOrder)
        assertTrue(sorted.indexOf("第2章") < sorted.indexOf("第10章"))
        assertTrue(sorted.indexOf("a9") < sorted.indexOf("a10"))
        assertEquals(0, NaturalOrder.compare("同名", "同名"))
    }

    @Test
    fun 扫描包含隐藏文件夹并跳过名单() {
        listOf("a.md", ".claude/b.md", ".git/c.md", "node_modules/d.md", "图/e.MMD", "图/f.png", ".trash/g.md").forEach { file(it) }
        val found = LibraryScanner(temp.root, extensions = Formats.core).files().map { it.path }.toSet()
        assertEquals(setOf("a.md", ".claude/b.md", "图/e.MMD"), found)
    }

    @Test
    fun 越界路径被拒绝() {
        file("库/a.md"); file("外面.md"); file("库外/b.md")
        val root = temp.root.resolve("库")
        assertNotNull(resolveInside(root, "a.md"))
        assertNull(resolveInside(root, "../外面.md"))
        assertNull(resolveInside(root, "../库外/b.md"))
        assertNull(resolveInside(root, "没有.md"))
    }

    @Test
    fun 改名后沿用原记录() {
        val c = diffLibrary(1, listOf(doc(7, "旧.md", "h")), listOf(scan("新/名.md")), emptyList(), 99) { "h" }
        assertTrue(c.insert.isEmpty())
        assertEquals(listOf(7L to "新/名.md"), c.update.map { it.id to it.path })
        assertNull(c.update.single().missingSince)
    }

    @Test
    fun 有多个相同内容时不猜测() {
        val c = diffLibrary(1, listOf(doc(7, "旧.md", "h")), listOf(scan("甲.md"), scan("乙.md")), emptyList(), 99) { "h" }
        assertEquals(2, c.insert.size)
        assertEquals(99L, c.update.single().missingSince)
    }

    @Test
    fun 内容不同则视为新文稿() {
        val c = diffLibrary(1, listOf(doc(7, "旧.md", "h")), listOf(scan("新.md")), emptyList(), 99) { "另一个" }
        assertEquals("新.md", c.insert.single().path)
        assertEquals(99L, c.update.single().missingSince)
    }

    @Test
    fun 读不了的文件夹不算删除_恢复的文件清除标记() {
        val known = listOf(doc(1, "锁/a.md"), doc(2, "b.md", missing = 3))
        val c = diffLibrary(1, known, listOf(scan("b.md")), listOf("锁/"), 99) { null }
        assertEquals(listOf(2L), c.update.map { it.id })
        assertNull(c.update.single().missingSince)
    }

    @Test
    fun 文件树与下一篇() {
        val items = listOf("b.md", "设计/第10章.md", "设计/第2章.md", "设计/图/x.mmd")
            .mapIndexed { i, p -> DocumentWithState(doc(i.toLong(), p), null, null, null) }
        assertEquals(2, buildTree(items, emptySet()).size)
        val rows = buildTree(items, setOf("设计"))
        assertEquals(3, (rows[0] as TreeRow.Folder).count)
        assertEquals(listOf("图", "第2章.md", "第10章.md", "b.md"), rows.drop(1).map {
            when (it) { is TreeRow.Folder -> it.name; is TreeRow.Document -> it.item.document.fileName }
        })
        assertEquals(null to "设计/第10章.md", neighbours(items, 2).let { (a, b) -> a?.document?.path to b?.document?.path })
        assertEquals("设计/第2章.md" to null, neighbours(items, 1).let { (a, b) -> a?.document?.path to b?.document?.path })
        assertEquals(null to null, neighbours(items, 99))
    }

    @Test
    fun 双链查找() {
        val index = LinkIndex(listOf("笔记/计划.md", "计划.md", "图/计划.png", "笔记/子/深.md", "归档/旧/深.md", "图/Hill.PNG", "笔记/a.b.md", "图/流程.mmd"))
        assertEquals("计划.md", index.find("笔记/x.md", "计划"))
        assertEquals("笔记/计划.md", index.find("笔记/x.md", "./计划"))
        assertEquals("计划.md", index.find("笔记/x.md", "../计划.md"))
        assertNull(index.find("x.md", "../计划.md"))
        assertEquals("笔记/子/深.md", index.find("笔记/子/y.md", "深"))
        assertEquals("归档/旧/深.md", index.find("x.md", "旧/深"))
        assertEquals("图/Hill.PNG", index.find("x.md", "hill.png"))
        assertEquals("笔记/a.b.md", index.find("x.md", "a.b"))
        assertEquals("图/流程.mmd", index.find("x.md", "流程"))
        assertNull(index.find("x.md", "划"))
        assertNull(index.find("x.md", " "))
    }

    @Test
    fun 散篇文件名() {
        assertEquals("周报.md", looseFileName("周报.md", "application/octet-stream"))
        assertEquals("图.mmd", looseFileName("图.MMD", null))
        assertEquals("周报.md", looseFileName("周报", "text/markdown"))
        assertEquals("_.._x.md", looseFileName("../../x.md", null))
        assertEquals("未命名.md", looseFileName(null, "text/markdown"))
        assertNull(looseFileName("程序.apk", "application/octet-stream"))
        assertEquals("说明.txt", looseFileName("说明.txt", "text/plain"))
        assertEquals("说明.txt", looseFileName("说明", "text/plain"))
        assertEquals("数据.csv", looseFileName("数据", "text/csv"))
        assertNull(looseFileName("运行.log", "text/plain"))
    }

    @Test
    fun 识别编码() {
        assertEquals("中文", decodeText("中文".toByteArray()))
        assertEquals("中文", decodeText("中文".toByteArray(Charset.forName("GB18030"))))
        assertEquals("中文", decodeText("\uFEFF中文".toByteArray()))
    }

    @Test
    fun 附加格式默认不列出() {
        assertTrue(AppSettings().shows("a/说明.md"))
        assertFalse(AppSettings().shows("a/数据.CSV"))
        assertFalse(AppSettings().shows("a/图.png"))
        assertTrue(AppSettings(showTexts = true).shows("a/数据.csv"))
        assertTrue(AppSettings(showImages = true).shows("a/图.png"))
        assertEquals("说明", doc(1, "a/说明.md").title)
        assertEquals("数据.csv", doc(1, "a/数据.csv").title)
    }

    @Test
    fun 跳过名单的输入() = assertEquals(setOf("附件", ".git"), parseFolders(" 附件/ \n\n.git\n附件"))

    @Test
    fun 搜索正文_所有词都要出现() {
        val text = "# 三极管\n\n  NPN 型的**三极管**\n别的内容\nnpn"
        assertNull(searchText(text, termsOf("npn 场效应")))
        val (hits, lines) = searchText(text, termsOf("npn  三极管 NPN"))!!
        assertEquals(3, lines)
        assertEquals(TextHit("三极管", "三极管", 0), hits[0])
        assertEquals(TextHit("NPN 型的**三极管**", "NPN", 0), hits[1])
    }

    @Test
    fun 搜索结果只取长行的一段() {
        val (hits, _) = searchText("前".repeat(500) + "目标" + "后".repeat(500), listOf("目标"))!!
        assertEquals("目标", hits[0].line.substring(hits[0].at, hits[0].at + 2))
        assertTrue(hits[0].line.length < 200)
    }

    @Test
    fun 搜索先给文件名再给正文() = runBlocking {
        file("硬件/三极管.md", "NPN 与 PNP")
        file("硬件/电容.md", "和三极管配合")
        file("硬件/坏图.png", "三极管")
        val docs = listOf("硬件/三极管.md", "硬件/电容.md", "硬件/坏图.png", "硬件/已删除.md").mapIndexed { i, p -> doc(i + 1L, p) }
        val states = search(temp.root, docs, termsOf("三极管")).toList()
        assertEquals(listOf("硬件/三极管.md"), states.first().names.map { it.path })
        assertTrue(states.first().texts.isEmpty())
        assertEquals(listOf("硬件/电容.md"), states.last().texts.map { it.document.path })
        assertFalse(states.last().running)
        assertEquals(listOf("硬件/三极管.md"), search(temp.root, docs, termsOf("硬件 三极")).toList().last().names.map { it.path })
    }
}
