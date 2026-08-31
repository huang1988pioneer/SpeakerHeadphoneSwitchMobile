package com.huang1988pioneer.speakerheadphoneswitchmobile

/** The small set of routes the product presents to a user. */
enum class RouteKind(val displayName: String, val shortName: String) {
    SPEAKER("手機喇叭", "喇叭"),
    WIRED_HEADPHONES("有線耳機", "耳機"),
    BLUETOOTH_SPEAKER("藍牙喇叭", "藍牙喇叭"),
    BLUETOOTH_HEADPHONES("藍牙耳機", "藍牙耳機"),
    OTHER("其他輸出", "其他"),
}

/** A saved, app-local destination role. It never changes Android's global default. */
enum class DefaultRouteSlot(val title: String, val acceptedKind: RouteKind) {
    SPEAKER("預設喇叭", RouteKind.SPEAKER),
    WIRED_HEADPHONES("預設耳機", RouteKind.WIRED_HEADPHONES),
    BLUETOOTH_SPEAKER("預設藍牙喇叭", RouteKind.BLUETOOTH_SPEAKER),
    BLUETOOTH_HEADPHONES("預設藍牙耳機", RouteKind.BLUETOOTH_HEADPHONES),
}

data class DefaultRoute(
    val slot: DefaultRouteSlot,
    val route: AudioRoute?,
    val savedName: String?,
)

data class AudioRoute(
    val id: String,
    val name: String,
    val kind: RouteKind,
    val deviceType: Int,
    val isCurrent: Boolean = false,
    val isSelectable: Boolean = true,
)

enum class StatusLevel {
    INFO,
    PROGRESS,
    SUCCESS,
    WARNING,
    ERROR,
}

data class RouteStatus(
    val title: String,
    val detail: String,
    val level: StatusLevel = StatusLevel.INFO,
)

data class RouteSnapshot(
    val current: AudioRoute?,
    val routes: List<AudioRoute>,
    val defaults: List<DefaultRoute>,
    val isBusy: Boolean,
    val status: RouteStatus,
) {
    val externalRoutes: List<AudioRoute>
        get() = routes.filter {
            it.kind == RouteKind.WIRED_HEADPHONES ||
                it.kind == RouteKind.BLUETOOTH_SPEAKER ||
                it.kind == RouteKind.BLUETOOTH_HEADPHONES
        }

    val toggleTarget: AudioRoute?
        get() = when (current?.kind) {
            RouteKind.SPEAKER -> defaults.preferredExternal(externalRoutes) ?: externalRoutes.firstOrNull()
            RouteKind.WIRED_HEADPHONES,
            RouteKind.BLUETOOTH_SPEAKER,
            RouteKind.BLUETOOTH_HEADPHONES,
            RouteKind.OTHER -> defaults.firstOrNull { it.slot == DefaultRouteSlot.SPEAKER }
                ?.route
                ?.takeIf { candidate -> routes.any { it.id == candidate.id } }
                ?: routes.firstOrNull { it.kind == RouteKind.SPEAKER }
            null -> null
        }

    private fun List<DefaultRoute>.preferredExternal(routes: List<AudioRoute>): AudioRoute? {
        val preferredSlots = listOf(
            DefaultRouteSlot.BLUETOOTH_HEADPHONES,
            DefaultRouteSlot.WIRED_HEADPHONES,
            DefaultRouteSlot.BLUETOOTH_SPEAKER,
        )
        return preferredSlots.asSequence()
            .mapNotNull { slot -> firstOrNull { it.slot == slot }?.route }
            .firstOrNull { candidate -> routes.any { it.id == candidate.id } }
    }
}
