package io.github.richizo.gander.export

import org.junit.Assert.assertEquals
import org.junit.Test

class MaskerTest {
    @Test
    fun keepsAmounts() {
        val text = "Compra de R$ 1234,56 e R$ 12.345,00 em 3x"
        assertEquals(text, mask(text))
    }

    @Test
    fun zeroesCardAndAccountNumbersKeepingShape() {
        assertEquals("cartão final 0000", mask("cartão final 4321"))
        assertEquals("0000 0000 0000 0000", mask("5412 7512 3412 3456"))
        assertEquals("conta 000000-0", mask("conta 123456-7"))
    }

    @Test
    fun zeroesCpfCnpjAndPhone() {
        assertEquals("000.000.000-00", mask("123.456.789-09"))
        assertEquals("***.000.000-**", mask("***.456.789-**"))
        assertEquals("00.000.000/0000-00", mask("12.345.678/0001-95"))
        assertEquals("(00) 00000-0000", mask("(11) 98765-4321"))
    }

    @Test
    fun replacesEmailAndRandomPixKey() {
        assertEquals("para pessoa@exemplo.com", mask("para joao.silva@gmail.com"))
        assertEquals(
            "chave 00000000-0000-0000-0000-000000000000",
            mask("chave 3f2a9c1e-7b4d-4e8a-9f10-ab12cd34ef56"),
        )
    }

    @Test
    fun keepsShortNumbersDatesAndTimes() {
        val text = "em 12x, dia 23/12 às 14:30"
        assertEquals(text, mask(text))
    }

    @Test
    fun keepsDateFollowedByTime() {
        val text = "em 23/12 14:30 e 23/12/2026 09:05"
        assertEquals(text, mask(text))
    }

    @Test
    fun zeroesNumberDisguisedAsAmount() {
        assertEquals("R$ 00000000000", mask("R$ 12345678909"))
    }

    @Test
    fun zeroesCpfWithUnusualSeparatorsOrPartiallyHidden() {
        assertEquals("000\u00a0000\u00a0000_00", mask("123\u00a0456\u00a0789_09"))
        assertEquals("***.000.***-**", mask("***.456.***-**"))
        assertEquals("000.***.***-00", mask("123.***.***-45"))
    }

    @Test
    fun zeroesShortAccountAndCardEndings() {
        assertEquals("conta 00-0 final 000", mask("conta 12-3 final 123"))
    }

    @Test
    fun zeroesPixKeyWithoutHyphens() {
        assertEquals(
            "chave 00000000000000000000000000000000",
            mask("chave 3f2a9c1e7b4d4e8a9f10ab12cd34ef56"),
        )
    }
}
