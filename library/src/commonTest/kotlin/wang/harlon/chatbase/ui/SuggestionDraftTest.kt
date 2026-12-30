package wang.harlon.chatbase.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class SuggestionDraftTest {

    private val prompts = listOf("Add chords:\n", "Polish:\n")

    @Test
    fun `空输入框直接填入`() = assertEquals("Add chords:\n", draftFor("Add chords:\n", "", prompts))

    @Test
    fun `已有文字接在后面`() = assertEquals("Add chords:\nla la", draftFor("Add chords:\n", "la la", prompts))

    @Test
    fun `换一个建议时替换开头_保留用户写的`() = assertEquals("Polish:\nla la", draftFor("Polish:\n", "Add chords:\nla la", prompts))

    @Test
    fun `重复点同一个不叠加`() = assertEquals("Polish:\nla", draftFor("Polish:\n", "Polish:\nla", prompts))
}
