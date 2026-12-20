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
    val gatePercent: Int?,
    val targetPercent: Int,
    val bluetoothSpeaker: Boolean,
    val bluetoothHeadphones: Boolean,
) {
    val offlineDefaults get() = defaults.filter { it.savedName != null && it.route == null }

    val toggleTarget: AudioRoute?
        get() {
            val speakers = listOf(DefaultRouteSlot.SPEAKER, DefaultRouteSlot.BLUETOOTH_SPEAKER)
            val headphones = listOf(DefaultRouteSlot.WIRED_HEADPHONES, DefaultRouteSlot.BLUETOOTH_HEADPHONES)
            val toHeadphones = current?.kind == RouteKind.SPEAKER || current?.kind == RouteKind.BLUETOOTH_SPEAKER
            val order = if (toHeadphones) {
                if (bluetoothHeadphones) headphones.reversed() else headphones
            } else {
                if (bluetoothSpeaker) speakers.reversed() else speakers
            }
            // Keep speaker-to-speaker switching available when no headphones are attached.
            val candidates = routes.filter { it.isSelectable && it.id != current?.id }
            for (slot in order + speakers) {
                val saved = defaults.firstOrNull { it.slot == slot }?.route
                candidates.firstOrNull { it.id == saved?.id }?.let { return it }
                candidates.firstOrNull { it.kind == slot.acceptedKind }?.let { return it }
            }
            return null
        }
}
