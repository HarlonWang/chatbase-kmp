package wang.harlon.chatbase.markdown

import kotlin.test.Test
import kotlin.test.assertEquals

class InlineSegmentTest {

    private fun math(latex: String) = MdInline.Math(latex, display = true)

    @Test
    fun blank_text_between_display_math_is_not_a_segment() {
        assertEquals(
            listOf(InlineSegment.Math("a", pending = false), InlineSegment.Math("b", pending = false)),
            splitInline(listOf(math("a"), MdInline.Text(" "), math("b"))),
        )
        assertEquals(
            listOf(InlineSegment.Math("a", pending = false), InlineSegment.Math("b", pending = false)),
            splitInline(listOf(math("a"), MdInline.SoftBreak, math("b"), MdInline.SoftBreak)),
        )
    }

    @Test
    fun text_around_display_math_is_kept() {
        val before = listOf(MdInline.Text("前文"), MdInline.SoftBreak)
        assertEquals(
            listOf(InlineSegment.Text(before), InlineSegment.Math("a", pending = false)),
            splitInline(before + math("a")),
        )
    }
}
