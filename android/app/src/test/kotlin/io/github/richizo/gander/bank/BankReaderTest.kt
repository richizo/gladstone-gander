package io.github.richizo.gander.bank

import io.github.richizo.gander.capture.Notice
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BankReaderTest {
    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int) =
        LocalDateTime.of(year, month, day, hour, minute).atZone(ZoneId.of("America/Sao_Paulo")).toInstant().toEpochMilli()

    private fun itau(text: String, postedAt: Long = millis(2027, 3, 10, 10, 21)) =
        read(Notice(packageName = "com.itau", text = text, postedAt = postedAt))

    private fun purchase(amount: String, store: String, day: String = "10/03", time: String = "10:20") =
        "Olá! Compra aprovada de R$ $amount em $store no dia $day às $time no seu cartão Itau. Boas compras."

    @Test
    fun readsSinglePurchase() {
        assertEquals(
            BankEvent(Kind.CARD_PURCHASE, "Itaú", 5130, "LOJA*EXEMPLO", 1, LocalDateTime.of(2027, 3, 10, 10, 20)),
            itau(purchase("51,30", "LOJA*EXEMPLO")),
        )
    }

    @Test
    fun readsInstallmentsKeepingTheTotal() {
        val event = itau(
            "Olá! Compra parcelada aprovada de R$ 300,00 em 3x em LOJA*EXEM no dia 10/03 às 10:20 no cartão Itau. Boas compras.",
        )
        assertEquals(30000L, event?.amountCents)
        assertEquals(3, event?.installments)
        assertEquals("LOJA*EXEM", event?.counterparty)
    }

    @Test
    fun keepsPixOnCreditAsACardPurchase() {
        val event = itau(purchase("103,50", "PIX Fulano"))
        assertEquals(Kind.CARD_PURCHASE, event?.kind)
        assertEquals("PIX Fulano", event?.counterparty)
    }

    @Test
    fun readsSentPixWithoutTheTaxId() {
        assertEquals(
            BankEvent(Kind.PIX_SENT, "Itaú", 7500, "Maria de Exemplo", 1, LocalDateTime.of(2027, 3, 10, 10, 21)),
            itau("Você enviou R$ 75,00 para Maria de Exemplo, CPF ***.000.000-**."),
        )
        assertEquals("Empresa Exemplo", itau("Você enviou R$ 1,00 para Empresa Exemplo, CNPJ 00.000.000/0000-00.")?.counterparty)
    }

    @Test
    fun readsThousandsNonBreakingSpaceAndBigText() {
        val notice = Notice(
            packageName = "com.itau",
            text = "Compra aprovada…",
            bigText = purchase("1.234,56", "LOJA").replace("R$ ", "R$\u00a0"),
            postedAt = millis(2027, 3, 10, 10, 21),
        )
        assertEquals(123456L, read(notice)?.amountCents)
    }

    @Test
    fun takesThePreviousYearWhenTheNoticeArrivesAfterNewYear() {
        val event = itau(purchase("1,00", "LOJA", "31/12", "23:59"), postedAt = millis(2027, 1, 1, 0, 1))
        assertEquals(LocalDateTime.of(2026, 12, 31, 23, 59), event?.at)
    }

    @Test
    fun rejectsWhatItDoesNotUnderstand() {
        assertNull(itau("Sua fatura de R$ 10,00 fechou."))
        assertNull(itau("Compra negada de R$ 10,00 em LOJA no dia 10/03 às 10:20 no seu cartão Itau."))
        assertNull(itau(purchase("1,00", "LOJA", "31/02")))
        assertNull(itau(purchase("1,00", "LOJA", "10/03", "25:00")))
        assertNull(itau("Compra parcelada aprovada de R$ 10,00 em LOJA no dia 10/03 às 10:20 no cartão Itau."))
        assertNull(itau(purchase("99999999999999999999,00", "LOJA")))
    }

    @Test
    fun rejectsZeroInstallmentsAndCommaInTheRecipient() {
        assertNull(itau("Compra parcelada aprovada de R$ 10,00 em 0x em LOJA no dia 10/03 às 10:20 no cartão Itau."))
        assertNull(itau("Você enviou R$ 1,00 para Fulano, agência 1, CPF ***.000.000-**."))
    }

    @Test
    fun readsAmountWithoutThousandsSeparator() {
        assertEquals(123456L, itau(purchase("1234,56", "LOJA"))?.amountCents)
    }

    @Test
    fun summarizesForTheScreen() {
        assertEquals("Compra: R$ 1.234,56 · LOJA · Itaú · 10/03 10:20", itau(purchase("1.234,56", "LOJA"))?.summary())
        assertEquals(
            "Compra: R$ 300,09 · LOJA · Itaú · 3x · 10/03 10:20",
            itau("Compra parcelada aprovada de R$ 300,09 em 3x em LOJA no dia 10/03 às 10:20 no cartão Itau.")?.summary(),
        )
        assertEquals(
            "Pix enviado: R$ 0,05 · Fulano · Itaú · 10/03 10:21",
            itau("Você enviou R$ 0,05 para Fulano, CPF ***.000.000-**.")?.summary(),
        )
    }

    @Test
    fun removesTaxIdsGluedToTheName() {
        listOf("12345678901", "123.456.789-01", "***.456.789-**", "00.000.000/0001-00").forEach { id ->
            assertEquals("Fulano de Tal", itau("Você enviou R$ 1,00 para Fulano de Tal $id, CNPJ 00.000.000/0000-00.")?.counterparty)
        }
        assertEquals("Fulano", itau(purchase("1,00", "12.345.678 Fulano"))?.counterparty)
        assertEquals("PIX Fulano", itau(purchase("1,00", "PIX Fulano 12345678901"))?.counterparty)
        assertNull(itau("Você enviou R$ 1,00 para 12345678901, CPF ***.000.000-**."))
    }

    @Test
    fun readsOnlyFromTheStartOfTheMessage() {
        assertNull(itau("Aviso: " + purchase("1,00", "LOJA")))
        val pix = itau("Você enviou R$ 1,00 para Compra aprovada de R$ 9,00 em X no dia 01/01 às 00:00 no cartão, CPF ***.000.000-**.")
        assertNull(pix?.takeIf { it.kind == Kind.CARD_PURCHASE })
    }

    @Test
    fun rejectsNonAsciiDigitsAndOversizedNames() {
        assertNull(itau(purchase("1,00", "LOJA", "\uD835\uDFCF\uD835\uDFD0/03")))
        assertNull(itau(purchase("1,00", "A".repeat(200))))
    }

    @Test
    fun takesTheNextYearWhenTheDeviceClockIsBehind() {
        val event = itau(purchase("1,00", "LOJA", "01/01", "00:00"), postedAt = millis(2026, 12, 31, 23, 59))
        assertEquals(LocalDateTime.of(2027, 1, 1, 0, 0), event?.at)
    }

    @Test
    fun fallsBackToTheShortText() {
        val notice = Notice(packageName = "com.itau", text = purchase("2,00", "LOJA"), bigText = "Ver detalhes")
        assertEquals(200L, read(notice.copy(postedAt = millis(2027, 3, 10, 10, 21)))?.amountCents)
    }

    private fun pan(text: String) =
        read(Notice(packageName = "br.com.bancopan.cartoes", text = text, postedAt = millis(2027, 3, 10, 10, 21)))

    private fun panPix(name: String, institution: String = "BANCO EXEMPLO - IP") =
        "Seu PIX para conta de $name, $institution, CPF ***.000.000-**, no valor de R$75,00 foi realizado com sucesso!"

    @Test
    fun readsPixSentFromPan() {
        assertEquals(
            BankEvent(Kind.PIX_SENT, "Pan", 7500, "Maria de Exemplo", 1, LocalDateTime.of(2027, 3, 10, 10, 21)),
            pan(panPix("Maria de Exemplo")),
        )
        assertEquals("Fulano", pan(panPix("Fulano 12345678901", "EXEMPLO, S.A."))?.counterparty)
    }

    @Test
    fun rejectsWhatPanDidNotConfirm() {
        assertNull(pan(panPix("Fulano").replace("foi realizado", "não foi realizado")))
        assertNull(pan("Aviso: " + panPix("Fulano")))
        assertNull(pan("Você recebeu um PIX no valor de R$75,00."))
        assertNull(itau(panPix("Fulano")))
    }

    private fun neon(text: String) =
        read(Notice(packageName = "br.com.neon", text = text, postedAt = millis(2027, 3, 10, 10, 21)))

    @Test
    fun readsPixSentFromNeonWithoutRecipient() {
        val event = neon("Você enviou um Pix no valor de R$ 75,00")
        assertEquals(BankEvent(Kind.PIX_SENT, "Neon", 7500, "", 1, LocalDateTime.of(2027, 3, 10, 10, 21)), event)
        assertEquals("Pix enviado: R$ 75,00 · Neon · 10/03 10:21", event?.summary())
    }

    @Test
    fun rejectsWhatNeonDidNotConfirm() {
        assertNull(neon("Você recebeu um Pix no valor de R$ 75,00"))
        assertNull(neon("Aviso: Você enviou um Pix no valor de R$ 75,00"))
        assertNull(neon("Você enviou um Pix no valor de R$ 75,00 que foi estornado"))
    }

    @Test
    fun doesNotFallBackToTheShortNeonTextWhenTheBigTextSaysMore() {
        val sent = "Você enviou um Pix no valor de R$ 75,00"
        val notice = Notice(packageName = "br.com.neon", text = sent, bigText = "$sent que foi estornado")
        assertNull(read(notice))
        assertEquals(7500L, read(notice.copy(bigText = sent))?.amountCents)
    }

    private fun wallet(text: String, title: String = "MERCADO EXEMPLO") = read(
        Notice(
            packageName = "com.google.android.apps.walletnfcrel",
            title = title,
            text = text,
            postedAt = millis(2027, 3, 10, 10, 21),
        ),
    )

    @Test
    fun readsPanCardPurchaseFromWallet() {
        assertEquals(
            BankEvent(Kind.WALLET_PURCHASE, "Pan", 5000, "MERCADO EXEMPLO", 1, LocalDateTime.of(2027, 3, 10, 10, 21)),
            wallet("R$\u00a050,00 com Cartão Pan Mastercard ••0000"),
        )
    }

    @Test
    fun ignoresOtherCardsAndFormatsFromWallet() {
        assertNull(wallet("R$ 1,00 com Cartão Itau Mastercard ••0000"))
        assertNull(wallet("R$ 1,00 com Cartão Panamericano ••0000"))
        assertNull(wallet("R$ 1,00 com Cartão Pan Mastercard ••0000 recusado"))
        assertNull(wallet("Pagamento de R$ 1,00 com Cartão Pan Mastercard ••0000"))
    }

    @Test
    fun keepsWalletPurchaseWithoutTheStoreNameOrTheCardDigits() {
        val text = "R$ 1,00 com Cartão Pan Crédito ••0000"
        assertEquals("", wallet(text, title = "")?.counterparty)
        assertEquals("LOJA", wallet(text, title = "LOJA ••1234")?.counterparty)
    }

    @Test
    fun readsOnlyTheBankApp() {
        assertNull(read(Notice(packageName = "com.outro", text = purchase("1,00", "LOJA"))))
    }
}
