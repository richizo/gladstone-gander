package io.github.richizo.gander.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureFilterTest {
    private val allowed = setOf("app.banco")

    private fun decide(text: String, pkg: String = "app.banco") =
        decide(Notice(packageName = pkg, text = text), allowed)

    @Test
    fun acceptsPurchaseFromAllowedApp() {
        assertEquals(Decision.Accept, decide("Compra de R$ 59,90 em PADARIA X"))
    }

    @Test
    fun acceptsNonBreakingSpaceAfterCurrency() {
        assertEquals(Decision.Accept, decide("Compra de R$\u00a059,90"))
    }

    @Test
    fun findsAmountInTitleBigTextOrLines() {
        val base = Notice(packageName = "app.banco")
        assertEquals(Decision.Accept, decide(base.copy(title = "R$ 1,00"), allowed))
        assertEquals(Decision.Accept, decide(base.copy(bigText = "R$ 1,00"), allowed))
        assertEquals(Decision.Accept, decide(base.copy(lines = listOf("oi", "R$ 1,00")), allowed))
    }

    @Test
    fun countsAllowedAppWithoutAmount() {
        assertEquals(Decision.Discard(Reason.NO_AMOUNT), decide("Sua fatura fechou"))
    }

    @Test
    fun ignoresOtherAppWithoutAmountWithoutCounting() {
        assertEquals(Decision.Ignore, decide("oi", pkg = "app.outro"))
    }

    @Test
    fun countsOtherAppWithAmountSoTheUserCanFindIt() {
        assertEquals(Decision.Discard(Reason.APP_NOT_ALLOWED), decide("R$ 10,00", pkg = "app.outro"))
    }

    @Test
    fun discardsCodesPasswordsAndTokens() {
        listOf(
            "Seu código é 123456 para compra de R$ 10,00",
            "Codigo de verificacao 9999. Valor R$ 10,00",
            "Senha temporária para R$ 10,00",
            "Use o token 8812 para Pix de R$ 10,00",
            "OTP 1234 R$ 10,00",
        ).forEach { assertEquals(it, Decision.Discard(Reason.SENSITIVE), decide(it)) }
    }

    @Test
    fun keepsPurchaseThatOnlyCitesAuthorizationCode() {
        assertEquals(Decision.Accept, decide("Compra R$ 10,00. Código de autorização 123456"))
    }

    @Test
    fun discardsMessages() {
        val notice = Notice(packageName = "app.banco", text = "me paga R$ 10", isMessage = true)
        assertEquals(Decision.Discard(Reason.MESSAGE), decide(notice, allowed))
    }

    @Test
    fun ignoresGroupSummary() {
        val notice = Notice(packageName = "app.banco", text = "R$ 10", isGroupSummary = true)
        assertEquals(Decision.Ignore, decide(notice, allowed))
    }

    @Test
    fun discardsCodesThatHideBehindAPurchase() {
        listOf(
            "Código de autorização: 482913. Não compartilhe. Compra R$ 10",
            "Use 482913 para confirmar a compra de R$ 10",
            "PIN 1234 compra R$ 10",
            "Seu código de autorização é 482913 para compra de R$ 10",
            "iToken 482913 para R$ 10",
            "CVC 123 R$ 10",
            "Suas senhas e R$ 10",
            "Seus códigos: R$ 10",
            "cód. 482913 R$ 10",
            "chave de segurança 482913 R$ 10",
        ).forEach { assertEquals(it, Decision.Discard(Reason.SENSITIVE), decide(it)) }
    }
}
