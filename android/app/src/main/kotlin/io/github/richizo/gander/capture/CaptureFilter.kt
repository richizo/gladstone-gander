package io.github.richizo.gander.capture

import kotlin.math.abs

enum class Reason { APP_NOT_ALLOWED, NO_AMOUNT, SENSITIVE, MESSAGE }

sealed interface Decision {
    data object Accept : Decision
    data object Ignore : Decision
    data class Discard(val reason: Reason) : Decision
}

private val amount = Regex("""R\$[\s\u00a0\u202f]*\d""")
private val fullAmount = Regex("""R\$[\s\u00a0\u202f]*[\d.,]*\d""")

// sempre segredo, mesmo que o aviso também descreva uma compra
private val alwaysSensitive = Regex(
    """\b(senhas?|i?token|tokens|otp|cvv|cvc|pin|chave de seguran[çc]a)\b|""" +
        """c[óo]digo d[ea] (autoriza|transa)\S*\s+(é|para)(?!\p{L})|""" +
        """compartilh|\b(use|digite|informe)\s+(o\s+)?(c[óo]digo\s+)?\d{4,8}\b""",
    RegexOption.IGNORE_CASE,
)

// "código de autorização/transação" acompanha compra legítima e não é segredo
private val code = Regex(
    """\bc[óo]d(\.|igos?\b)(?!\s*(d[ea]\s+)?(autoriza|transa))""",
    RegexOption.IGNORE_CASE,
)

private const val REDELIVERY_WINDOW_MS = 60_000L

fun decide(notice: Notice, allowed: Set<String>): Decision {
    if (notice.isGroupSummary) return Decision.Ignore
    val content = notice.content()
    val isAllowed = notice.packageName in allowed
    return when {
        !amount.containsMatchIn(content) ->
            if (isAllowed) Decision.Discard(Reason.NO_AMOUNT) else Decision.Ignore
        !isAllowed -> Decision.Discard(Reason.APP_NOT_ALLOWED)
        notice.isMessage -> Decision.Discard(Reason.MESSAGE)
        alwaysSensitive.containsMatchIn(content) || code.containsMatchIn(content) -> Decision.Discard(Reason.SENSITIVE)
        else -> Decision.Accept
    }
}

/** Android reentrega o mesmo aviso ao atualizá-lo e ao reconectar o serviço. */
enum class Match { SAME, UPDATE, OTHER }

fun match(old: Notice, new: Notice): Match {
    val sameEvent = new.whenAt > 0 && old.whenAt == new.whenAt
    val sameContent = old.content() == new.content()
    return when {
        sameContent && (sameEvent || abs(new.postedAt - old.postedAt) <= REDELIVERY_WINDOW_MS) -> Match.SAME
        // exigir os mesmos valores impede que um app com horário fixo sobrescreva outra compra
        sameEvent && old.amounts() == new.amounts() -> Match.UPDATE
        else -> Match.OTHER
    }
}

private fun Notice.content() = (listOf(title, text, bigText) + lines).joinToString("\n")

private fun Notice.amounts() = fullAmount.findAll(content()).map { it.value.filter(Char::isDigit) }.toSet()
