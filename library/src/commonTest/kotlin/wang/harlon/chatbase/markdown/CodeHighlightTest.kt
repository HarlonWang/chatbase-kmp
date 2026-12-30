package wang.harlon.chatbase.markdown

import dev.snipme.highlights.model.SyntaxThemes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 哪些代码块上色：和弦谱等纯文本不上色，真正的代码照旧。 */
class CodeHighlightTest {

    private val theme = SyntaxThemes.default()
    private fun styles(code: String, language: String) = highlightCode(code, language, theme).spanStyles

    @Test
    fun `纯文本与未标语言的代码块不上色`() {
        val chords = "G – D/F# – Em7 – Cadd9"
        for (language in listOf("text", " Text ", "plaintext", "chords", "")) {
            assertEquals(chords, highlightCode(chords, language, theme).text)
            assertTrue(styles(chords, language).isEmpty(), "language=[$language]")
        }
    }

    @Test
    fun `代码仍然上色_含不认识的语言名`() {
        assertTrue(styles("val a = 1 // note", "kt").isNotEmpty())
        assertTrue(styles("def f(): # note", "python").isNotEmpty())
        assertTrue(styles("{ \"a\": \"b\" }", "json").isNotEmpty())
    }
}
