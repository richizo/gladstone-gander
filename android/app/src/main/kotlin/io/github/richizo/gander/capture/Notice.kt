package io.github.richizo.gander.capture

data class Notice(
    val packageName: String,
    val key: String = "",
    val title: String = "",
    val text: String = "",
    val bigText: String = "",
    val lines: List<String> = emptyList(),
    val isMessage: Boolean = false,
    val isGroupSummary: Boolean = false,
    val postedAt: Long = 0,
    val whenAt: Long = 0,
)
