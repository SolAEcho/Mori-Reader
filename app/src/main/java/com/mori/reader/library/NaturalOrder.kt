package com.mori.reader.library

import java.text.Collator
import java.util.Locale

/** 自然顺序："第2章"排在"第10章"之前，中文按拼音。 */
object NaturalOrder : Comparator<String> {
    private val collator = ThreadLocal.withInitial { Collator.getInstance(Locale.CHINA) }
    private val chunk = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val x = chunk.findAll(a).map { it.value }.toList()
        val y = chunk.findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val c = compareChunk(x[i], y[i])
            if (c != 0) return c
        }
        return if (x.size != y.size) x.size - y.size else a.compareTo(b)
    }

    private fun compareChunk(a: String, b: String): Int {
        if (!a[0].isDigit() || !b[0].isDigit()) return collator.get()!!.compare(a, b)
        val x = a.trimStart('0')
        val y = b.trimStart('0')
        return if (x.length != y.length) x.length - y.length else x.compareTo(y)
    }
}
