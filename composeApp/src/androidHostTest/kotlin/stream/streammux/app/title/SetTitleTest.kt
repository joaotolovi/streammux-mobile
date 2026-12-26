package stream.streammux.app.title

import org.junit.Assert.assertEquals
import org.junit.Test

class SetTitleTest {
    /** About as many letters as a line of the page holds at each size. */
    private val room = listOf(22, 27, 33)

    private fun set(title: String) = setTitle(title) { text, size ->
        var lines = 1; var used = 0
        text.split(' ').forEach { if (used > 0 && used + 1 + it.length > room[size]) { lines++; used = it.length } else used += it.length + if (used > 0) 1 else 0 }
        lines
    }

    @Test
    fun `a short title stands whole in one large line`() = listOf("Barbie", "A Bela e a Fera", "Romeu e Julieta", "Duna: Parte 2")
        .forEach { assertEquals(SetTitle(it, 0), set(it)) }

    @Test
    fun `a name is parted from its adventure`() {
        assertEquals(SetTitle("Harry Potter", 0, "e as Relíquias da Morte: Parte 2"), set("Harry Potter e as Relíquias da Morte: Parte 2"))
        assertEquals(SetTitle("Indiana Jones", 0, "and the Last Crusade"), set("Indiana Jones and the Last Crusade"))
        assertEquals(SetTitle("Percy Jackson", 0, "y el ladrón del rayo"), set("Percy Jackson y el ladrón del rayo"))
    }

    @Test
    fun `a dash parts before a colon does`() {
        assertEquals(SetTitle("Missão: Impossível", 0, "O Acerto Final"), set("Missão: Impossível - O Acerto Final"))
        assertEquals(SetTitle("O Senhor dos Anéis", 0, "O Retorno do Rei"), set("O Senhor dos Anéis: O Retorno do Rei"))
        assertEquals(SetTitle("Star Wars: Episódio V", 0, "O Império Contra-Ataca"), set("Star Wars: Episódio V - O Império Contra-Ataca"))
    }

    @Test
    fun `a title that says nothing gets smaller and stays whole`() {
        assertEquals(SetTitle("Homem-Aranha no Aranhaverso", 1), set("Homem-Aranha no Aranhaverso"))
        assertEquals(SetTitle("Branca de Neve e os Sete Anões", 1), set("Branca de Neve e os Sete Anões"))
        val long = "Dr. Fantástico ou: Como Aprendi a Parar de me Preocupar e Amar a Bomba"
        assertEquals(SetTitle(long, 2), set(long))
    }
}
