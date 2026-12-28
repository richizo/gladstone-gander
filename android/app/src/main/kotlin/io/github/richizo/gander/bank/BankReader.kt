package io.github.richizo.gander.bank

import io.github.richizo.gander.capture.Notice
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Kind { CARD_PURCHASE, WALLET_PURCHASE, PIX_SENT }

/** Campos que um dia vão ao servidor; o texto do aviso e o CPF ficam no aparelho. */
data class BankEvent(
    val kind: Kind,
    val bank: String,
    val amountCents: Long,
    /** Vazio quando o aviso não diz quem recebeu. */
    val counterparty: String,
    val installments: Int,
    val at: LocalDateTime,
)

private val zone = ZoneId.of("America/Sao_Paulo")
private val brazil = Locale.forLanguageTag("pt-BR")
private val shortDate = DateTimeFormatter.ofPattern("dd/MM HH:mm")

private const val SPACE = """[\s\u00a0\u202f]+"""
private const val AMOUNT = """R\$[\s\u00a0\u202f]*([0-9][0-9.]*,[0-9]{2})"""

private val itauPurchase = Regex(
    """^\s*(?:Olá!$SPACE)?Compra$SPACE(parcelada$SPACE)?aprovada${SPACE}de$SPACE$AMOUNT$SPACE(?:em$SPACE([0-9]{1,2})x$SPACE)?""" +
        """em$SPACE(.{1,80}?)${SPACE}no${SPACE}dia$SPACE([0-9]{2})/([0-9]{2})${SPACE}às$SPACE([0-9]{2}):([0-9]{2})""" +
        """${SPACE}no$SPACE(?:seu$SPACE)?cart[ãa]o""",
)

private val itauPix = Regex(
    """^\s*Você${SPACE}enviou$SPACE$AMOUNT${SPACE}para$SPACE([^,\n]{1,80}),$SPACE(?:CPF|CNPJ)""",
)

private val panPix = Regex(
    """^\s*Seu${SPACE}PIX${SPACE}para${SPACE}conta${SPACE}de$SPACE([^,\n]{1,80}),.{1,160}?""" +
        """no${SPACE}valor${SPACE}de$SPACE$AMOUNT${SPACE}foi${SPACE}realizado""",
)

// o aviso termina no valor; qualquer continuação pode ser estorno ou falha
private val neonPix = Regex(
    """^\s*Você${SPACE}enviou${SPACE}um${SPACE}Pix${SPACE}no${SPACE}valor${SPACE}de$SPACE$AMOUNT\.?\s*$""",
)

private const val WALLET = "com.google.android.apps.walletnfcrel"

// só o Pan: ler no Wallet o cartão de um banco sem leitor de compra testado arriscaria lançar em dobro
private val panWallet = Regex(
    """^\s*$AMOUNT${SPACE}com${SPACE}Cartão${SPACE}Pan$SPACE(?:\p{L}+$SPACE){0,3}••(?:$SPACE)?[0-9]{4}\s*$""",
)

// razão social de MEI costuma trazer o CPF ou o CNPJ dentro do nome
private val taxId = Regex("""[0-9*•Xx][0-9*•Xx./-]{9,}""")

private val readers: Map<String, (String, Long) -> BankEvent?> = mapOf(
    "com.itau" to { content, postedAt -> readItauPurchase(content, postedAt) ?: readItauPix(content, postedAt) },
    "br.com.bancopan.cartoes" to ::readPanPix,
    "br.com.neon" to ::readNeonPix,
)

// o leitor depende de onde o texto termina; o curto esconderia a continuação do longo
private val wholeTextOnly = setOf("br.com.neon")

fun hasReader(packageName: String) = packageName == WALLET || packageName in readers

fun BankEvent.summary(): String {
    val label = if (kind == Kind.PIX_SENT) "Pix enviado" else "Compra"
    val value = String.format(brazil, "R$ %,d,%02d", amountCents / 100, amountCents % 100)
    val parts = listOfNotNull(value, counterparty.ifEmpty { null }, bank, "${installments}x".takeIf { installments > 1 }, at.format(shortDate))
    return "$label: ${parts.joinToString(" · ")}"
}

fun read(notice: Notice): BankEvent? {
    if (notice.packageName == WALLET) return readWallet(notice)
    val reader = readers[notice.packageName] ?: return null
    val contents = if (notice.packageName in wholeTextOnly) {
        sequenceOf(notice.bigText.ifEmpty { notice.text })
    } else {
        sequenceOf(notice.bigText, notice.text)
    }
    return contents.firstNotNullOfOrNull { reader(it, notice.postedAt) }
}

private fun readItauPurchase(content: String, postedAt: Long): BankEvent? {
    val (installmentFlag, amount, count, store, day, month, hour, minute) =
        itauPurchase.find(content)?.destructured ?: return null
    // sem o número de parcelas não há como dividir o total; melhor não ler
    if (installmentFlag.isNotEmpty() && count.isEmpty()) return null
    val installments = count.ifEmpty { "1" }.toInt()
    if (installments < 1) return null
    val posted = dateTime(postedAt)
    // o aviso não traz o ano: vale o que fica mais perto da chegada
    val at = (-1..1).mapNotNull { offset ->
        try {
            LocalDateTime.of(posted.year + offset, month.toInt(), day.toInt(), hour.toInt(), minute.toInt())
        } catch (_: DateTimeException) {
            null
        }
    }.minByOrNull { Duration.between(posted, it).abs() } ?: return null
    return BankEvent(
        kind = Kind.CARD_PURCHASE,
        bank = "Itaú",
        amountCents = cents(amount) ?: return null,
        counterparty = withoutTaxId(store) ?: return null,
        installments = installments,
        at = at,
    )
}

private fun readItauPix(content: String, postedAt: Long): BankEvent? {
    val (amount, recipient) = itauPix.find(content)?.destructured ?: return null
    return pixSent("Itaú", amount, withoutTaxId(recipient) ?: return null, postedAt)
}

private fun readPanPix(content: String, postedAt: Long): BankEvent? {
    val (recipient, amount) = panPix.find(content)?.destructured ?: return null
    return pixSent("Pan", amount, withoutTaxId(recipient) ?: return null, postedAt)
}

private fun readNeonPix(content: String, postedAt: Long): BankEvent? {
    val (amount) = neonPix.find(content)?.destructured ?: return null
    return pixSent("Neon", amount, "", postedAt)
}

private val cardTail = Regex("""[*•]{2,}[\s\u00a0]*[0-9]{4}""")

// o nome da loja vem no título, não no texto; sem nome a compra vai assim mesmo, para não se perder
private fun readWallet(notice: Notice): BankEvent? {
    val (amount) = panWallet.find(notice.bigText.ifEmpty { notice.text })?.destructured ?: return null
    val store = notice.title.replace(cardTail, "").trim().takeIf { it.length <= 80 && '\n' !in it }.orEmpty()
    return BankEvent(
        kind = Kind.WALLET_PURCHASE,
        bank = "Pan",
        amountCents = cents(amount) ?: return null,
        counterparty = withoutTaxId(store).orEmpty(),
        installments = 1,
        at = dateTime(notice.postedAt).withSecond(0).withNano(0),
    )
}

private fun pixSent(bank: String, amount: String, counterparty: String, postedAt: Long): BankEvent? {
    return BankEvent(
        kind = Kind.PIX_SENT,
        bank = bank,
        amountCents = cents(amount) ?: return null,
        counterparty = counterparty,
        installments = 1,
        at = dateTime(postedAt).withSecond(0).withNano(0),
    )
}

private fun withoutTaxId(name: String) = name.replace(taxId, "").trim(' ', '-', '.').ifEmpty { null }

private fun dateTime(millis: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)

private fun cents(amount: String) = amount.filter(Char::isDigit).toLongOrNull()
