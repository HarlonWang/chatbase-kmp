package wang.harlon.chatbase.markdown

/**
 * 段落切分后的渲染片段：文字组按 inline 渲染，图片与块级公式各自独占一行。
 */
internal sealed interface InlineSegment {
    /** 连续的可内联节点（含相对路径等不可加载的图片，按 alt 文本渲染；含行内公式）。 */
    data class Text(val nodes: List<MdInline>) : InlineSegment

    /** 可块级展示的网络图片。 */
    data class Image(val url: String, val alt: String) : InlineSegment

    /** 混在段落文字里的块级公式（`$$…$$` / `\[…\]`），按块级样式独占一行。 */
    data class Math(val latex: String, val pending: Boolean) : InlineSegment
}

/**
 * 把段落的 inline 子节点切分为「文字组 / 图片 / 块级公式」交替序列。
 * 仅 http/https 绝对 URL 的图片提升为 [InlineSegment.Image]，其余原样留在文字组。
 */
internal fun splitInline(inline: List<MdInline>): List<InlineSegment> {
    val segments = ArrayList<InlineSegment>()
    val pending = ArrayList<MdInline>()
    fun flushText() {
        // 只剩空白与换行（如同一行两个 `$$…$$` 之间的空格）不成段，否则会渲染出一行空白
        if (pending.any { !it.isBlankInline() }) segments.add(InlineSegment.Text(pending.toList()))
        pending.clear()
    }
    inline.forEach { node ->
        when {
            node is MdInline.Image && node.destination.isHttpUrl() -> {
                flushText()
                segments.add(InlineSegment.Image(url = node.destination, alt = node.children.plainText()))
            }
            node is MdInline.Math && node.display -> {
                flushText()
                segments.add(InlineSegment.Math(node.latex, node.pending))
            }
            else -> pending.add(node)
        }
    }
    flushText()
    return segments
}

private fun String.isHttpUrl(): Boolean =
    startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)

private fun MdInline.isBlankInline(): Boolean =
    this == MdInline.SoftBreak || this == MdInline.HardBreak || (this is MdInline.Text && literal.isBlank())
