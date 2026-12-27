package app.justread.text

/** 净化后的一段正文。仅长度变化的匹配需要记录坐标，trim 位移单独保存。 */
internal class ReaderParagraph(
    val text: String,
    private val leading: Int = 0,
    private val changes: List<RuleOffsets> = emptyList(),
) {
    /** 逐条向前应用替换，原文两端被裁掉的空白落在显示边界。 */
    fun displayOffset(source: Int): Int {
        var offset = (source - leading).coerceAtLeast(0)
        for (change in changes) offset = change.convert(offset, reverse = false)
        return offset.coerceAtMost(text.length)
    }

    /** 倒序还原原文坐标。删除留下的同一边界指向下一处仍可见的原文。 */
    fun sourceOffset(display: Int): Int {
        var offset = display.coerceIn(0, text.length)
        for (i in changes.indices.reversed()) offset = changes[i].convert(offset, reverse = true)
        return offset + leading
    }
}

/** 一条规则内的匹配互不重叠，按输入和输出的结束偏移均有序。用紧凑数组避免逐字替换时为每次命中分配对象。 */
internal class RuleOffsets {
    private var ends = IntArray(0)
    private var size = 0
    val isEmpty: Boolean get() = size == 0

    /** 只在互不重叠的单次匹配内对齐保留的前后缀，如「广告雪」替换为「雪」时应指向原文的雪。 */
    fun record(input: String, start: Int, end: Int, value: String) {
        if (end - start == value.length) return
        val limit = minOf(end - start, value.length)
        var prefix = 0
        while (prefix < limit && input[start + prefix] == value[prefix]) prefix++
        var suffix = 0
        while (suffix < limit - prefix && input[end - 1 - suffix] == value[value.lastIndex - suffix]) suffix++
        // 纯追加仍归属本次匹配的末字，不能把新增文字记到下一个未改动字符。
        if (prefix == end - start) prefix = 0
        if (prefix > 0 && value[prefix - 1].isHighSurrogate()) prefix--
        if (suffix > 0 && input[end - suffix].isLowSurrogate()) suffix--
        append(start + prefix, end - suffix, value.length - prefix - suffix)
    }

    // 三元组保存输入起点、输入终点、输出终点。输出起点由上一组的长度差求得。
    private fun append(start: Int, end: Int, replacementLength: Int) {
        val shift = if (size == 0) 0 else ends[size - 1] - ends[size - 2]
        if (size == ends.size) ends = ends.copyOf(maxOf(12, size * 2))
        ends[size++] = start
        ends[size++] = end
        ends[size++] = start + shift + replacementLength
    }

    /** 未改动区间精确平移。替换内部保留相对位置，超出时取目标末字，空区间取相邻边界。 */
    fun convert(offset: Int, reverse: Boolean): Int {
        val from = if (reverse) 2 else 1
        val to = 3 - from
        var low = 0
        var high = size / 3
        while (low < high) {
            val mid = (low + high) ushr 1
            if (ends[mid * 3 + from] <= offset) low = mid + 1 else high = mid
        }
        val next = low * 3
        val shift = if (next == 0) 0 else ends[next - 3 + to] - ends[next - 3 + from]
        if (next == size) return offset + shift
        val targetStart = ends[next] + if (reverse) 0 else shift
        val targetLast = maxOf(targetStart, ends[next + to] - 1)
        return minOf(offset + shift, targetLast)
    }
}
