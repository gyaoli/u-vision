package com.example.data.usb

import java.text.Collator
import java.util.Locale

/**
 * Human-friendly natural comparator supporting Chinese Pinyin, English A-Z, and embedded numbers
 * (e.g. "第2集" comes before "第10集", "4K 科幻" sorts predictably with Chinese folder names).
 */
object NaturalNameComparator : Comparator<String> {

    private val tokenRegex = Regex("""(\d+|\D+)""")

    override fun compare(a: String?, b: String?): Int {
        val left = a.orEmpty().trim()
        val right = b.orEmpty().trim()
        if (left == right) return 0

        val collator = Collator.getInstance(Locale.CHINA).apply {
            strength = Collator.PRIMARY
        }

        val leftTokens = tokenRegex.findAll(left).map { it.value }.toList()
        val rightTokens = tokenRegex.findAll(right).map { it.value }.toList()
        val limit = minOf(leftTokens.size, rightTokens.size)

        for (i in 0 until limit) {
            val lt = leftTokens[i]
            val rt = rightTokens[i]
            val lNum = lt.toBigIntegerOrNull()
            val rNum = rt.toBigIntegerOrNull()

            val cmp = if (lNum != null && rNum != null) {
                val numCmp = lNum.compareTo(rNum)
                if (numCmp != 0) numCmp else lt.length.compareTo(rt.length)
            } else {
                collator.compare(lt, rt)
            }
            if (cmp != 0) return cmp
        }
        return leftTokens.size.compareTo(rightTokens.size)
    }
}
