package io.github.richizo.gander.ui

/**
 * O Android não informa se o início automático em segundo plano da Xiaomi está ligado,
 * então nesses aparelhos o último passo depende da confirmação de quem usa.
 */
data class SetupStatus(
    val selectedApps: Int,
    val hasAccess: Boolean,
    val batteryUnrestricted: Boolean,
    val confirmedByUser: Boolean,
    val hasHiddenAutostart: Boolean,
) {
    val appsDone get() = selectedApps > 0
    val backgroundDone get() = confirmedByUser || (batteryUnrestricted && !hasHiddenAutostart)
    val doneCount get() = listOf(appsDone, hasAccess, backgroundDone).count { it }
    val ready get() = doneCount == STEPS
    val backgroundDetail get() = when {
        confirmedByUser && !batteryUnrestricted -> "Confirmado por você, mas o Android ainda indica restrição de bateria"
        confirmedByUser -> "Confirmado por você"
        backgroundDone -> "Sem restrições de bateria"
        batteryUnrestricted -> "Bateria sem restrições. Confira o início automático em segundo plano e confirme."
        hasHiddenAutostart -> "Tire a restrição de bateria e ligue o início automático em segundo plano"
        else -> "A bateria ainda está com restrição"
    }

    companion object {
        const val STEPS = 3
    }
}
