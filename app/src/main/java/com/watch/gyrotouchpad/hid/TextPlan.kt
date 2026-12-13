package com.watch.gyrotouchpad.hid

/** Validate the entire message before sending a single report. Never persist entered text. */
class TextPlan private constructor(
    val text: String,
    val keys: List<Pair<Int, Int>>,
    val invalidAt: Int
) {
    val valid get() = text.isNotEmpty() && invalidAt == -1
    val containsControl get() = text.any { it == '\n' || it == '\t' }
    fun unsent(delivered: Int) = text.drop(delivered.coerceIn(0, text.length))

    companion object {
        const val LIMIT = 2000
        fun prepare(input: String): TextPlan {
            val text = input.replace("\r\n", "\n").replace('\r', '\n')
            val invalidAt = text.indexOfFirst { it !in ' '..'~' && it != '\n' && it != '\t' }
            if (invalidAt >= 0 || text.length > LIMIT) {
                return TextPlan(text, emptyList(), if (invalidAt >= 0) invalidAt else LIMIT)
            }
            val keys = ArrayList<Pair<Int, Int>>(text.length)
            HidKeyMapper.sendAsciiViaHid(text) { vk, mod -> keys.add(vk to mod) }
            return TextPlan(text, keys, if (keys.size == text.length) -1 else keys.size)
        }
    }
}
