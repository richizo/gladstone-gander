package io.github.richizo.gander.export

import io.github.richizo.gander.capture.Notice
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SampleExporterTest {
    @Test
    fun exportsMaskedFieldsOnly() {
        val notice = Notice(
            packageName = "app.banco",
            key = "0|app.banco|1|segredo|10",
            title = "Cartão 4321",
            text = "R$ 10,00 CPF 123.456.789-09",
            bigText = "conta 123456",
            lines = listOf("final 9999"),
        )
        val json = exportSamples(listOf(notice))
        val sample = JSONArray(json).getJSONObject(0)

        assertEquals("app.banco", sample.getString("app"))
        assertEquals("Cartão 0000", sample.getString("titulo"))
        assertEquals("R$ 10,00 CPF 000.000.000-00", sample.getString("texto"))
        assertEquals("conta 000000", sample.getString("textoLongo"))
        assertEquals("final 0000", sample.getJSONArray("linhas").getString(0))
        assertFalse(json.contains("segredo"))
    }
}
