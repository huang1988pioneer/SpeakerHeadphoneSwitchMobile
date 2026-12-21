package com.huang1988pioneer.speakerheadphoneswitchmobile

import android.media.AudioDeviceInfo
import java.util.Locale

/**
 * Maps Android's device types to the product vocabulary.  Type is preferred;
 * the name fallback covers OEMs that report a generic USB/BLE type.
 */
object AudioRouteClassifier {
    fun isPlaybackOutput(type: Int): Boolean = when (type) {
        AudioDeviceInfo.TYPE_TELEPHONY, AudioDeviceInfo.TYPE_REMOTE_SUBMIX,
        AudioDeviceInfo.TYPE_BUS -> false
        else -> true
    }

    fun classify(deviceType: Int, productName: CharSequence?): RouteKind {
        return when {
            deviceType == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> RouteKind.SPEAKER
            deviceType == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                deviceType == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                deviceType == AudioDeviceInfo.TYPE_USB_DEVICE ||
                deviceType == AudioDeviceInfo.TYPE_USB_HEADSET -> RouteKind.WIRED_HEADPHONES
            deviceType == AudioDeviceInfo.TYPE_BLE_SPEAKER -> RouteKind.BLUETOOTH_SPEAKER
            deviceType == AudioDeviceInfo.TYPE_BLE_HEADSET -> RouteKind.BLUETOOTH_HEADPHONES
            deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                deviceType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> classifyBluetoothName(productName)
            else -> classifyName(productName?.toString().orEmpty())
        }
    }

    private fun classifyBluetoothName(productName: CharSequence?): RouteKind {
        val name = productName?.toString().orEmpty()
        val normalized = name.lowercase(Locale.ROOT)
        val headphoneTokens = listOf(
            "headphone", "headset", "earphone", "耳機", "耳塞", "earbud", "airpod", "buds", "quietcomfort",
            "wh-", "wf-", "momentum", "freebuds", "galaxy buds", "pixel buds",
        )
        if (headphoneTokens.any { normalized.contains(it) }) return RouteKind.BLUETOOTH_HEADPHONES
        val speakerTokens = listOf(
            "speaker", "soundbar", "loudspeaker", "soundlink", "homepod", "sonos",
            "jbl flip", "jbl charge", "jbl xtreme", "jbl boombox", "ue boom",
            "megaboom", "wonderboom", "echo", "nest audio", "beats pill", "roam",
        )
        return if (speakerTokens.any { normalized.contains(it) } || name.contains("喇叭")) {
            RouteKind.BLUETOOTH_SPEAKER
        } else {
            RouteKind.BLUETOOTH_HEADPHONES
        }
    }

    private fun classifyName(value: String): RouteKind {
        val name = value.lowercase(Locale.ROOT)
        if (name.contains("headphone") || name.contains("headset") ||
            name.contains("earphone") || name.contains("earbud") ||
            name.contains("airpods") || value.contains("耳機") || value.contains("耳塞")
        ) {
            return if (name.contains("bluetooth") || name.contains("wireless") ||
                name.contains("airpods") || value.contains("藍牙")
            ) RouteKind.BLUETOOTH_HEADPHONES else RouteKind.WIRED_HEADPHONES
        }
        if (name.contains("speaker") || name.contains("soundbar") ||
            name.contains("loudspeaker") || value.contains("喇叭")
        ) {
            return if (name.contains("bluetooth") || name.contains("藍牙")) {
                RouteKind.BLUETOOTH_SPEAKER
            } else RouteKind.SPEAKER
        }
        return RouteKind.OTHER
    }

    fun sortPriority(kind: RouteKind): Int = when (kind) {
        RouteKind.BLUETOOTH_HEADPHONES -> 0
        RouteKind.BLUETOOTH_SPEAKER -> 1
        RouteKind.WIRED_HEADPHONES -> 2
        RouteKind.SPEAKER -> 3
        RouteKind.OTHER -> 4
    }
}
