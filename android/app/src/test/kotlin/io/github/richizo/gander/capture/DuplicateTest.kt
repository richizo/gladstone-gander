package io.github.richizo.gander.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicateTest {
    private fun notice(text: String = "R$ 10,00 em X", postedAt: Long = 1_000, whenAt: Long = 1) =
        Notice(packageName = "app.banco", key = "k", text = text, postedAt = postedAt, whenAt = whenAt)

    @Test
    fun sameEventTimeAndContentIsARedelivery() {
        assertEquals(Match.SAME, match(notice(), notice(postedAt = 3_600_000)))
    }

    @Test
    fun quickRepostIsARedelivery() {
        assertEquals(Match.SAME, match(notice(), notice(postedAt = 40_000, whenAt = 2)))
    }

    @Test
    fun laterIdenticalPurchaseIsNew() {
        assertEquals(Match.OTHER, match(notice(), notice(postedAt = 120_000, whenAt = 2)))
    }

    @Test
    fun rewrittenTextOfTheSameEventIsAnUpdate() {
        assertEquals(Match.UPDATE, match(notice(), notice(text = "R$ 10,00 em X aprovada")))
    }

    @Test
    fun differentAmountNeverOverwrites() {
        assertEquals(Match.OTHER, match(notice(), notice(text = "R$ 25,00 em Y")))
    }
}
