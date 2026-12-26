package io.github.pnthang04.vad.notes

import java.util.Locale

/**
 * Writes spoken Vietnamese numbers with digits: "hai mươi lăm phần trăm" becomes "25%".
 *
 * Only wording that cannot mean anything else is changed. A single digit stays a word, because "năm" is also
 * "year" and "không" is also "not". Short forms such as "một trăm hai" (120) stay words too.
 * `reference/spoken_numbers.py` contains the same rules and is tested on the same examples.
 */
internal object SpokenNumbers {
    private val ONES = mapOf("một" to 1, "hai" to 2, "ba" to 3, "bốn" to 4, "tư" to 4, "năm" to 5, "sáu" to 6,
        "bảy" to 7, "bẩy" to 7, "tám" to 8, "chín" to 9)
    private val DIGITS = ONES - "tư" + ("không" to 0)
    private val SHORT = mapOf("mốt" to 1, "tư" to 4, "lăm" to 5)
    private val SCALES = mapOf("tỷ" to 1_000_000_000L, "tỉ" to 1_000_000_000L, "triệu" to 1_000_000L,
        "nghìn" to 1_000L, "ngàn" to 1_000L)
    private val ZERO = setOf("linh", "lẻ")
    private val CLOCK = setOf("giờ", "phút", "giây")
    private const val PHONE = 7 // Digits read one by one, as in a telephone number.
    private val WORD = Regex("(.*?)([,.?!:;]*)")

    private class Found<T>(val value: T, val end: Int)

    /** Lower-case words between two punctuation marks. Reading outside of them gives an empty word. */
    private class Words(private val words: List<String>) {
        operator fun get(index: Int) = words.getOrElse(index) { "" }

        fun digits(from: Int): Int {
            var end = from
            while (get(end) in DIGITS) end++
            return end
        }

        fun join(from: Int, end: Int) = (from until end).joinToString("") { DIGITS.getValue(get(it)).toString() }
    }

    /** Replaces the numbers in a text. A number never crosses a punctuation mark. */
    fun write(text: String): String {
        val source = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val parts = source.map { checkNotNull(WORD.matchEntire(it)).groupValues }
        val result = ArrayList<String>()
        var begin = 0
        while (begin < source.size) {
            var end = begin
            while (end < source.lastIndex && parts[end][2].isEmpty()) end++
            val words = Words(parts.subList(begin, end + 1).map { it[1].lowercase(Locale.ROOT) })
            var at = begin
            while (at <= end) {
                val found = convert(words, at - begin)
                if (found == null) result += source[at++]
                else {
                    at = begin + found.end
                    result += found.value + parts[at - 1][2]
                }
            }
            begin = end + 1
        }
        return result.joinToString(" ")
    }

    private fun convert(words: Words, i: Int): Found<String>? {
        val run = words.digits(i)
        if (run - i >= PHONE && words[run] !in SHORT && words[run] != "mươi" && words[run] != "trăm" && words[run] !in SCALES) {
            return Found(words.join(i, run), run)
        }
        // A year read digit by digit.
        if (words[i - 1] == "năm" && run - i == 4 && (words[i] == "một" || words[i] == "hai" && words[i + 1] == "không")) {
            return Found(words.join(i, run), run)
        }
        // "ngày sáu tháng tư"
        val digit = ONES[words[i]]
        if (digit != null && (words[i - 1] == "ngày" && words[i + 1] == "tháng" ||
                words[i - 1] == "tháng" && words[i - 3] == "ngày")) return Found("$digit", i + 1)
        val whole = whole(words, i) ?: if (words[i] == "không" && words[i + 1] == "phẩy") Found(0L, i + 1) else return null
        var text = written(whole.value, words[i - 1] == "năm")
        var end = whole.end
        var sure = whole.value >= 10
        if (words[end] == "phẩy") {
            val fraction = belowHundred(words, end + 1)
            val digits = words.digits(end + 1)
            if (fraction != null || digits > end + 1) {
                text += "," + (fraction?.value ?: words.join(end + 1, digits))
                end = fraction?.end ?: digits
                sure = true
            }
        }
        if (words[end] == "phần" && words[end + 1] == "trăm") return Found("$text%", end + 2)
        return if (sure || words[end] in CLOCK) Found(text, end) else null
    }

    /** The longest whole number that starts here, or null when it is not certain. */
    private fun whole(words: Words, i: Int): Found<Long>? {
        var total = 0L
        var at = i
        var limit = Long.MAX_VALUE
        while (true) {
            val part = belowThousand(words, at, total > 0) ?: break
            val scale = SCALES[words[part.end]]?.takeIf { it < limit }
            if (scale == null) {
                if (part.value < 10 && part.end == at + 1 && total > 0) {
                    // "hai nghìn năm" is two thousand years. "hai nghìn hai" is a short form of 2200.
                    if (words[at] == "năm") break
                    return null
                }
                total += part.value
                at = part.end
                break
            }
            total += part.value * scale
            at = part.end + 1
            limit = scale
        }
        val next = words[at]
        if (at == i || next == "rưỡi" || next == "trăm" || next in SCALES) return null
        // "một trăm hai" is a short form of 120.
        if (total >= 100 && next in ONES && next != "năm") return null
        return Found(total, at)
    }

    /** @param inner True after thousands, where "không trăm" and "linh năm" are possible. */
    private fun belowThousand(words: Words, i: Int, inner: Boolean): Found<Int>? {
        val digit = DIGITS[words[i]]
        if (digit != null && words[i + 1] == "trăm" && (digit > 0 || inner)) {
            val hundreds = digit * 100
            val tens = ONES[words[i + 2]]
            val ones = ONES[words[i + 3]]
            if (words[i + 2] in ZERO && ones != null) return Found(hundreds + ones, i + 4)
            belowHundred(words, i + 2)?.let { return Found(hundreds + it.value, it.end) }
            // "chín trăm bảy tám" is 978.
            val after = words[i + 4]
            if (tens != null && ones != null && after !in DIGITS && after !in SCALES && after != "trăm" && after != "mươi" &&
                words[i + 2] != "năm" && words[i + 3] != "năm") return Found(hundreds + tens * 10 + ones, i + 4)
            return Found(hundreds, i + 2)
        }
        if (inner && words[i] in ZERO) ONES[words[i + 1]]?.let { return Found(it, i + 2) }
        return belowHundred(words, i) ?: if (digit != null && digit > 0) Found(digit, i + 1) else null
    }

    /** From 10 to 99. */
    private fun belowHundred(words: Words, i: Int): Found<Int>? {
        val after = words[i + 1]
        if (words[i] == "mười") {
            if (after == "lăm") return Found(15, i + 2)
            // "mười năm" is ten years, and "mười tư" is not used.
            return ONES[after]?.takeIf { after != "năm" && after != "tư" }?.let { Found(10 + it, i + 2) } ?: Found(10, i + 1)
        }
        val tens = DIGITS[words[i]]?.takeIf { it >= 2 } ?: return null
        if (after == "mươi") {
            val last = words[i + 2]
            val ones = SHORT[last] ?: ONES[last]?.takeIf { last != "năm" && last != "một" }
            return if (ones != null) Found(tens * 10 + ones, i + 3) else Found(tens * 10, i + 2)
        }
        // "hai lăm", but not "thứ hai tư".
        val ones = SHORT[after]?.takeIf { after != "tư" || words[i - 1] != "thứ" } ?: return null
        return Found(tens * 10 + ones, i + 2)
    }

    private fun written(value: Long, year: Boolean): String {
        for ((size, name) in listOf(1_000_000_000L to "tỷ", 1_000_000L to "triệu")) {
            if (value >= size && value % size == 0L) return "${grouped(value / size)} $name"
        }
        return if (year || value < 10_000) "$value" else grouped(value)
    }

    private fun grouped(value: Long) = String.format(Locale.ROOT, "%,d", value).replace(',', '.')
}
