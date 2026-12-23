package io.github.richizo.gander.export

private val email = Regex("""[\w.+-]+@[\w-]+(\.[\w-]+)+""")
private val randomKey =
    Regex("""\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b""", RegexOption.IGNORE_CASE)

private val longHex = Regex("""\b[0-9a-f]{24,}\b""", RegexOption.IGNORE_CASE)
private val partialCpf = Regex("""[\d*]{3}\.[\d*]{3}\.[\d*]{3}-[\d*]{2}""")
private val labelledNumber =
    Regex("""\b(conta|final|ag[êe]ncia|ag\.)[\s\u00a0]*:?[\s\u00a0]*\d[\d-]*""", RegexOption.IGNORE_CASE)

private const val SPACE = """[\s\u00a0\u202f]"""

// valor, data e hora vêm antes na alternância para serem consumidos antes das demais sequências
private val protectedOrNumber = Regex(
    """(R\$$SPACE*(?:\d{1,3}(?:\.\d{3})+|\d{1,6})(?:,\d{1,2})?(?!\d))""" +
        """|(\b\d{1,2}/\d{1,2}(?:/(?:\d{4}|\d{2}))?(?![-./]?\d))""" +
        """|(\b\d{1,2}:\d{2}\b)""" +
        """|\d+(?:(?:[.\-/_–—\s\u00a0\u202f]|\)$SPACE?)\d+)*""",
)

private const val MIN_SENSITIVE_DIGITS = 4

private fun String.zeroed() = replace(Regex("""\d"""), "0")

/** Zera dígitos em vez de remover, para a amostra manter o formato que as regras vão ler. */
fun mask(input: String): String {
    val text = input
        .replace(email, "pessoa@exemplo.com")
        .replace(randomKey, "00000000-0000-0000-0000-000000000000")
        .replace(longHex) { "0".repeat(it.value.length) }
        .replace(partialCpf) { it.value.zeroed() }
        .replace(labelledNumber) { it.value.zeroed() }
    return protectedOrNumber.replace(text) { match ->
        val value = match.value
        val isProtected = match.groups[1] != null || match.groups[2] != null || match.groups[3] != null
        if (isProtected || value.count { it.isDigit() } < MIN_SENSITIVE_DIGITS) value else value.zeroed()
    }
}
