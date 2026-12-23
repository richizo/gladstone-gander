package io.github.richizo.gander.export

import io.github.richizo.gander.capture.Notice
import org.json.JSONArray
import org.json.JSONObject

fun exportSamples(notices: List<Notice>): String {
    val samples = JSONArray()
    notices.forEach { notice ->
        samples.put(
            JSONObject()
                .put("app", notice.packageName)
                .put("titulo", mask(notice.title))
                .put("texto", mask(notice.text))
                .put("textoLongo", mask(notice.bigText))
                .put("linhas", JSONArray(notice.lines.map(::mask))),
        )
    }
    return samples.toString(2)
}
