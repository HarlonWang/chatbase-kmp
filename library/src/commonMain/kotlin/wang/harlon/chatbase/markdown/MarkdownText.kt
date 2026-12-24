package wang.harlon.chatbase.markdown

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

private val QUOTE_BAR_WIDTH = 3.dp

/**
 * 将 Markdown 源串解析并以原生 Compose 渲染。
 *
 * 性能要点：`remember(markdown)` 缓存解析后的 AST，非流式下整段内容终态后只解析一次，
 * 列表滚动重组不会重复解析。
 *
 * @param streaming 内容仍在流式追加：末尾未写完的行与块级公式按半截处理，不让它把已渲染的内容改成别的结构
 * @param onImageClick 段落里 http/https 图片被点击时回调（入参为图片 URL），默认无动作
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = LocalTextStyle.current,
    streaming: Boolean = false,
    onImageClick: (String) -> Unit = {},
) {
    val document = remember(markdown, streaming) {
        if (streaming) parseMarkdown(markdown.withoutPendingSetextUnderline(), streaming = true) else parseMarkdown(markdown)
    }
    Column(modifier = modifier) {
        MarkdownBlocks(document.blocks, textStyle, onImageClick)
    }
}

/** 渲染一组块级节点（文档、列表项、引用块的子节点）。 */
@Composable
private fun MarkdownBlocks(blocks: List<MdBlock>, textStyle: TextStyle, onImageClick: (String) -> Unit) {
    blocks.forEachIndexed { index, block ->
        if (index > 0) Spacer(Modifier.padding(top = 4.dp))
        BlockNode(block, textStyle, onImageClick)
    }
}

@Composable
private fun BlockNode(block: MdBlock, textStyle: TextStyle, onImageClick: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val inlineStyles = InlineStyles(
        codeBackground = colors.surfaceVariant,
        linkColor = colors.primary,
    )
    when (block) {
        is MdBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                3 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            }.copy(fontWeight = FontWeight.Bold)
            InlineText(block.inline, style, inlineStyles)
        }

        is MdBlock.Paragraph -> {
            val segments = splitInline(block.inline)
            if (segments.all { it is InlineSegment.Text }) {
                InlineText(block.inline, textStyle, inlineStyles)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    segments.forEach { segment ->
                        when (segment) {
                            is InlineSegment.Text -> InlineText(segment.nodes, textStyle, inlineStyles)
                            is InlineSegment.Image ->
                                MarkdownImage(url = segment.url, alt = segment.alt, onClick = onImageClick)
                            is InlineSegment.Math ->
                                if (segment.pending) PendingMathBlock(textStyle) else MathBlock(segment.latex, textStyle)
                        }
                    }
                }
            }
        }

        is MdBlock.CodeBlock -> CodeBlock(code = block.literal, language = block.language)

        is MdBlock.Math -> if (block.pending) PendingMathBlock(textStyle) else MathBlock(block.latex, textStyle)

        is MdBlock.BulletList -> ListBlock(block.items, textStyle, ordered = false, start = 1, onImageClick = onImageClick)

        is MdBlock.OrderedList ->
            ListBlock(block.items, textStyle, ordered = true, start = block.start, onImageClick = onImageClick)

        is MdBlock.Quote -> {
            val barColor = colors.outline
            // 竖条画在内容背后而不是并排放一个等高组件：等高要靠固有高度测量，引用里的公式、表格不一定支持
            Column(
                Modifier
                    .drawBehind {
                        val barWidth = QUOTE_BAR_WIDTH.toPx()
                        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - barWidth else 0f
                        drawRect(barColor, topLeft = Offset(x, 0f), size = Size(barWidth, size.height))
                    }
                    .padding(start = QUOTE_BAR_WIDTH + 8.dp),
            ) { MarkdownBlocks(block.blocks, textStyle, onImageClick) }
        }

        is MdBlock.ThematicBreak -> HorizontalDivider(Modifier.padding(vertical = 4.dp))

        is MdBlock.Table -> MarkdownTable(block, textStyle, inlineStyles)
    }
}

@Composable
private fun ListBlock(
    items: List<List<MdBlock>>,
    textStyle: TextStyle,
    ordered: Boolean,
    start: Int,
    onImageClick: (String) -> Unit,
) {
    Column {
        items.forEachIndexed { index, item ->
            Row {
                val marker = if (ordered) "${start + index}. " else "•  "
                // 按首行基线对齐：首行被行内高公式撑高时，标记跟着文字走，不停在行顶
                Text(
                    marker,
                    style = textStyle,
                    fontWeight = if (ordered) FontWeight.Normal else FontWeight.Bold,
                    modifier = Modifier.alignByBaseline(),
                )
                Column(Modifier.alignByBaseline()) { MarkdownBlocks(item, textStyle, onImageClick) }
            }
        }
    }
}

@Composable
private fun MarkdownTable(table: MdBlock.Table, textStyle: TextStyle, styles: InlineStyles) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column {
            TableRowView(
                cells = table.header,
                textStyle = textStyle.copy(fontWeight = FontWeight.Bold),
                styles = styles,
                background = colors.surfaceContainerHighest,
            )
            table.rows.forEachIndexed { index, row ->
                // 斑马纹：奇数行加浅底，偶数行透明
                val zebra = if (index % 2 == 1) colors.surfaceContainerLow else Color.Transparent
                TableRowView(row, textStyle, styles, background = zebra)
            }
        }
    }
}

@Composable
private fun TableRowView(cells: List<MdTableCell>, textStyle: TextStyle, styles: InlineStyles, background: Color) {
    Row(Modifier.fillMaxWidth().background(background)) {
        cells.forEach { cell ->
            // GFM 列对齐：解析器已归一为 MdAlign
            val align = when (cell.alignment) {
                MdAlign.CENTER -> TextAlign.Center
                MdAlign.END -> TextAlign.End
                MdAlign.START -> TextAlign.Start
            }
            InlineText(
                cell.inline,
                textStyle,
                styles,
                textAlign = align,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/** inline 渲染所需的主题相关样式（在 @Composable 中取色后传入纯函数构建器）。 */
private data class InlineStyles(val codeBackground: Color, val linkColor: Color)

/**
 * 一段 inline 节点渲染成一个 `Text`。行内公式预测量后作为 `InlineTextContent` 占位嵌入，
 * 测量失败的公式退回行内代码样式显示源码。
 */
@Composable
private fun InlineText(
    nodes: List<MdInline>,
    style: TextStyle,
    styles: InlineStyles,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
) {
    val hasMath = remember(nodes) { nodes.containsMath() }
    if (!hasMath) {
        Text(buildInline(nodes, styles), style = style, textAlign = textAlign, modifier = modifier)
        return
    }
    val config = rememberMathConfig(style)
    val measurer = rememberMathMeasurer(config)
    // 与绘制时的系统主题一致，占位内容才会直接画预测量结果，不再按另一种主题重测
    val dark = isSystemInDarkTheme()
    // 字体异步加载完成后 measurer 换新实例，公式随之按真正的数学字体重新测量
    val pendingContent = rememberPendingInlineMath(styles.codeBackground)
    val (text, inlineContent) = remember(nodes, styles, measurer, config, dark, pendingContent) {
        val content = LinkedHashMap<String, InlineTextContent>()
        val annotated = buildAnnotatedString {
            appendInline(nodes, styles) { math ->
                val latex = math.latex
                val inline = if (math.pending) pendingContent else measurer.inlineContent(latex, config, dark)
                if (inline == null) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = styles.codeBackground)) {
                        append(latex)
                    }
                } else {
                    val id = "math:${content.size}"
                    content[id] = inline
                    appendInlineContent(id, latex)
                }
            }
        }
        annotated to content
    }
    val mathStyle = remember(style, inlineContent) { style.fitInlineMath(inlineContent.values) }
    Text(text, style = mathStyle, textAlign = textAlign, inlineContent = inlineContent, modifier = modifier)
}

/**
 * 有行内公式比固定行高还高时，这一段改用字体自然行高。
 * Android 上固定 lineHeight 会把每行压回同一高度，带上下限的求和、分式等占位撑不开行，压到上下相邻的行；
 * 只放开含高公式的段落，其余段落行距不变。iOS 的固定行高本就会被占位撑开，不动。
 */
private fun TextStyle.fitInlineMath(contents: Collection<InlineTextContent>): TextStyle {
    if (!fixedLineHeightClipsPlaceholders || !lineHeight.isSpecified) return this
    val lineHeightSp = when {
        lineHeight.isSp -> lineHeight.value
        fontSize.isSp -> lineHeight.value * fontSize.value
        else -> return this
    }
    val tall = contents.any { it.placeholder.height.isSp && it.placeholder.height.value > lineHeightSp }
    return if (tall) copy(lineHeight = TextUnit.Unspecified) else this
}

private fun List<MdInline>.containsMath(): Boolean = any { node ->
    when (node) {
        is MdInline.Math -> true
        is MdInline.Emphasis -> node.children.containsMath()
        is MdInline.Strong -> node.children.containsMath()
        is MdInline.Link -> node.children.containsMath()
        is MdInline.Image -> node.children.containsMath()
        else -> false
    }
}

private fun buildInline(nodes: List<MdInline>, styles: InlineStyles): AnnotatedString = buildAnnotatedString {
    // 没有公式的路径：公式节点不会出现，兜底按源码追加
    appendInline(nodes, styles) { math -> append(math.latex) }
}

private fun AnnotatedString.Builder.appendInline(
    nodes: List<MdInline>,
    styles: InlineStyles,
    appendMath: AnnotatedString.Builder.(math: MdInline.Math) -> Unit,
) {
    nodes.forEach { node ->
        when (node) {
            is MdInline.Text -> append(node.literal)
            is MdInline.Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                appendInline(node.children, styles, appendMath)
            }
            is MdInline.Strong -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendInline(node.children, styles, appendMath)
            }
            is MdInline.Code -> withStyle(
                SpanStyle(fontFamily = FontFamily.Monospace, background = styles.codeBackground),
            ) { append(node.literal) }

            is MdInline.Link -> withLink(
                LinkAnnotation.Url(
                    url = node.destination,
                    styles = TextLinkStyles(
                        SpanStyle(color = styles.linkColor, textDecoration = TextDecoration.Underline),
                    ),
                ),
            ) { appendInline(node.children, styles, appendMath) }

            // 无法块级展示的图片（标题/表格内、相对路径等）降级为 alt 文本
            is MdInline.Image -> appendInline(node.children, styles, appendMath)

            // 标题、表格单元格里的块级公式没有独立一行可占，一律按行内渲染
            is MdInline.Math -> appendMath(node)

            MdInline.SoftBreak -> append(" ")
            MdInline.HardBreak -> append("\n")
        }
    }
}
