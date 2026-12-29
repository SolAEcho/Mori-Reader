package com.mori.reader.search

import com.mori.reader.data.DocumentEntity
import com.mori.reader.library.Formats
import com.mori.reader.library.NaturalOrder
import com.mori.reader.library.resolveInside
import com.mori.reader.reading.decodeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.IOException

/** 正文里的一处结果。[line] 是原文的一行，太长时只取前后一段；[term] 是其中命中的词，从 [at] 开始。 */
data class TextHit(val line: String, val term: String, val at: Int)

data class TextResult(val document: DocumentEntity, val hits: List<TextHit>, /** 命中的总行数。 */ val lines: Int)

data class SearchState(
    val names: List<DocumentEntity> = emptyList(),
    val texts: List<TextResult> = emptyList(),
    val running: Boolean = false,
    /** 结果太多，提前停止了。 */
    val truncated: Boolean = false,
)

/** 按空格拆成几个词，每个词都要出现。 */
fun termsOf(query: String): List<String> = query.split(Regex("\\s+")).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

/** 文件名里至少有一个词，其余的词可以出现在文件夹名里。 */
fun nameMatches(document: DocumentEntity, terms: List<String>): Boolean =
    terms.all { document.path.contains(it, ignoreCase = true) } && terms.any { document.fileName.contains(it, ignoreCase = true) }

private const val HITS_PER_DOCUMENT = 3
private const val AROUND = 80
private val LEAD = Regex("^\\s*(?:(?:#{1,6}|>|[-*+]|\\d+\\.)\\s+)*")

/** 在一篇文字里找；有词没出现时返回空。 */
fun searchText(text: String, terms: List<String>): Pair<List<TextHit>, Int>? {
    val lower = text.lowercase()
    if (terms.isEmpty() || !terms.all { it.lowercase() in lower }) return null
    val hits = mutableListOf<TextHit>()
    var lines = 0
    for (line in text.lineSequence()) {
        val (at, term) = line.findAnyOf(terms, ignoreCase = true) ?: continue
        lines++
        if (hits.size == HITS_PER_DOCUMENT) continue
        val start = (at - AROUND).coerceAtLeast(0)
        val part = line.substring(start, (at + term.length + AROUND).coerceAtMost(line.length))
        // 行首的标题、列表和引用符号不显示。
        val lead = LEAD.find(part)!!.value.length.takeIf { start == 0 && it <= at } ?: 0
        hits += TextHit(part.substring(lead).trimEnd(), line.substring(at, at + term.length), at - start - lead)
    }
    return hits to lines
}

private const val MAX_BYTES = 20L * 1024 * 1024
private const val MAX_DOCUMENTS = 200

/** 先给出文件名结果，再逐个读取文件查找正文，边找边报告。 */
fun search(root: File, documents: List<DocumentEntity>, terms: List<String>): Flow<SearchState> = flow {
    val ordered = documents.sortedWith(compareBy(NaturalOrder) { it.path })
    var state = SearchState(ordered.filter { nameMatches(it, terms) }, running = true)
    emit(state)
    for (document in ordered) {
        currentCoroutineContext().ensureActive()
        if (Formats.extension(document.path) !in Formats.texts) continue
        val file = resolveInside(root, document.path)?.takeIf { it.length() <= MAX_BYTES } ?: continue
        val text = try {
            decodeText(file.readBytes())
        } catch (_: IOException) {
            continue
        }
        val (hits, lines) = searchText(text, terms) ?: continue
        state = state.copy(texts = state.texts + TextResult(document, hits, lines))
        if (state.texts.size == MAX_DOCUMENTS) {
            state = state.copy(truncated = true)
            break
        }
        emit(state)
    }
    emit(state.copy(running = false))
}.flowOn(Dispatchers.IO)
