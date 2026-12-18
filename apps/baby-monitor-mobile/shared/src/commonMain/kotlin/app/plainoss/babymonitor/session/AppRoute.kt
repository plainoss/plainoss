package app.plainoss.babymonitor.session

/** Screens outside a running session. */
sealed interface AppRoute {
    /** Baby phone or parent phone. */
    data object Mode : AppRoute
    data object NurserySetup : AppRoute
    data object NurseryPair : AppRoute
    data class NurseryPaired(val parentName: String) : AppRoute
    data object ParentScan : AppRoute
    data object ParentCode : AppRoute
    data class ParentPaired(val roomId: String) : AppRoute
    data object NurseryHome : AppRoute
    data object ParentHome : AppRoute
    data object Settings : AppRoute
}

/**
 * The screens under the mode screen for [mode]: its start screen, or pairing first when that mode has nothing paired
 * yet. Every launch opens on the mode screen itself; permissions are requested only at the tap that needs them.
 */
fun modeStack(mode: PhoneMode, app: AppState): List<AppRoute> = when (mode) {
    PhoneMode.BABY -> listOf(AppRoute.Mode, if (app.pairings.nursery == null) AppRoute.NurseryPair else AppRoute.NurseryHome)
    PhoneMode.PARENT -> listOf(AppRoute.Mode, if (app.pairings.parents.isEmpty()) AppRoute.ParentScan else AppRoute.ParentHome)
}
