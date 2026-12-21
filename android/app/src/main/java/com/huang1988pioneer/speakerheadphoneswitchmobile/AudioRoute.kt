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
    BLUETOOTH_HEADPHONES("預設藍牙耳機", RouteKind.BLUETOOTH_HEADPHONES);

    fun resolve(routes: Collection<AudioRoute>, savedId: String?, savedName: String?): DefaultRoute {
        val candidates = routes.filter { it.kind == acceptedKind && it.isSelectable }
        // Android can reuse a transient port ID for a different device.
        val checkName = savedId?.startsWith("device:") == true && !savedName.isNullOrBlank()
        val match = candidates.firstOrNull {
            it.id == savedId && (!checkName || it.name.equals(savedName, ignoreCase = true))
        }
            // A generic label shown when metadata is unavailable cannot identify a device.
            ?: if (savedId?.startsWith("bt:") == true || savedName == acceptedKind.displayName) null else {
                // v1.2 and devices without a Bluetooth address use transient port IDs.
                candidates.singleOrNull { it.name.equals(savedName, ignoreCase = true) }
            }
        return DefaultRoute(this, match, savedName)
    }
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
) {
    companion object {
        val Idle = RouteStatus("", "")
    }
}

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
            val active = current ?: return null
            val speakers = listOf(DefaultRouteSlot.SPEAKER, DefaultRouteSlot.BLUETOOTH_SPEAKER)
                .let { if (bluetoothSpeaker) it.reversed() else it }
            val headphones = listOf(DefaultRouteSlot.WIRED_HEADPHONES, DefaultRouteSlot.BLUETOOTH_HEADPHONES)
                .let { if (bluetoothHeadphones) it.reversed() else it }
            // Fall back to another speaker if there are no headphones.
            val order = if (active.kind == RouteKind.SPEAKER || active.kind == RouteKind.BLUETOOTH_SPEAKER)
                headphones + speakers else speakers
            val candidates = routes.filter { it.isSelectable && it.id != active.id }
            for (slot in order) {
                val saved = defaults.firstOrNull { it.slot == slot }?.route
                candidates.firstOrNull { it.id == saved?.id }?.let { return it }
                candidates.firstOrNull { it.kind == slot.acceptedKind }?.let { return it }
            }
            return null
        }
}
