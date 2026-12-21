package com.huang1988pioneer.speakerheadphoneswitchmobile

import org.junit.Assert.*
import org.junit.Test

class RouteSelectionTest {
    private val phone = AudioRoute("phone", "Pixel", RouteKind.SPEAKER, 2)
    private val buds = AudioRoute("buds", "AirPods Pro", RouteKind.BLUETOOTH_HEADPHONES, 8)
    private val slot = DefaultRouteSlot.BLUETOOTH_HEADPHONES

    @Test fun savedIdWinsOverAnEarlierDeviceWithTheSameName() {
        val routes = listOf(buds.copy(id = "other"), buds)
        assertEquals(buds, slot.resolve(routes, buds.id, buds.name).route)
    }

    @Test fun anOfflineBluetoothDeviceIsNotReplacedByAnotherAddressWithTheSameName() {
        val other = buds.copy(id = "bt:other:8")
        assertNull(slot.resolve(listOf(other), "bt:saved:8", buds.name).route)
    }

    @Test fun phoneCallTransportIsNotAUserSelectableMediaOutput() {
        assertFalse(AudioRouteClassifier.isPlaybackOutput(android.media.AudioDeviceInfo.TYPE_TELEPHONY))
        assertTrue(AudioRouteClassifier.isPlaybackOutput(android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
    }

    private fun snapshot(current: AudioRoute?, vararg options: AudioRoute) = RouteSnapshot(
        current, options.toList(), emptyList(), false, RouteStatus("", ""), 0, 50, false, false,
    )

    @Test fun noAutomaticSwitchUntilMediaOutputIsKnown() {
        assertNull(snapshot(null, phone, buds).toggleTarget)
    }

    @Test fun prefersWiredUnlessBluetoothIsRequestedAndConnected() {
        val wired = AudioRoute("wire", "Cable", RouteKind.WIRED_HEADPHONES, 4)
        val state = snapshot(phone, phone, buds, wired)
        assertEquals(wired, state.toggleTarget)
        assertEquals(buds, state.copy(bluetoothHeadphones = true).toggleTarget)
        assertEquals(wired, state.copy(bluetoothHeadphones = true, routes = listOf(phone, wired)).toggleTarget)
    }

    @Test fun speakerPreferenceWorksInBothDirections() {
        val box = AudioRoute("box", "SoundLink", RouteKind.BLUETOOTH_SPEAKER, 8)
        val state = snapshot(buds, phone, buds, box)
        assertEquals(phone, state.toggleTarget)
        assertEquals(box, state.copy(bluetoothSpeaker = true).toggleTarget)
        assertEquals(buds, state.copy(current = box).toggleTarget)
    }

    @Test fun ambiguousNamesDoNotAcquireAStarAfterReconnect() {
        val second = buds.copy(id = "other")
        assertNull(slot.resolve(listOf(buds, second), "lost", buds.name).route)
        assertEquals(second, slot.resolve(listOf(second), "lost", buds.name).route)
    }

    @Test fun disconnectedOrDisabledDeviceIsNeverOffered() {
        assertNull(snapshot(phone, phone, buds.copy(isSelectable = false)).toggleTarget)
    }

    @Test fun phoneAloneLeavesSavedHeadphonesOffline() {
        val saved = slot.resolve(listOf(phone), buds.id, buds.name)
        val state = snapshot(phone, phone).copy(defaults = listOf(saved), bluetoothHeadphones = true)
        assertNull(state.toggleTarget)
        assertEquals(listOf(saved), state.offlineDefaults)
    }

    @Test fun missingBluetoothMetadataCannotIdentifyAnotherPortByItsFallbackLabel() {
        val unnamed = buds.copy(id = "device:22:8", name = slot.acceptedKind.displayName)
        assertEquals(unnamed, slot.resolve(listOf(unnamed), unnamed.id, unnamed.name).route)
        assertNull(slot.resolve(listOf(unnamed), "device:11:8", unnamed.name).route)
    }

    @Test fun reusedPortDoesNotStealDefaultFromReconnectedHeadphones() {
        val replacement = buds.copy(id = "device:11:8", name = "Other Buds")
        val original = buds.copy(id = "device:22:8")
        assertNull(slot.resolve(listOf(replacement), replacement.id, buds.name).route)
        assertEquals(original, slot.resolve(listOf(replacement, original), replacement.id, buds.name).route)
    }

    @Test fun stableBluetoothIdSurvivesRename() {
        val renamed = buds.copy(id = "bt:saved:8", name = "Renamed")
        assertEquals(renamed, slot.resolve(listOf(renamed), renamed.id, buds.name).route)
    }

    @Test fun genericBluetoothSpeakerCannotReplaceThePhoneSpeaker() {
        for (name in listOf("客廳藍牙喇叭", "Bluetooth Speaker")) {
            val kind = AudioRouteClassifier.classify(android.media.AudioDeviceInfo.TYPE_UNKNOWN, name)
            val box = AudioRoute("box", name, kind, 0)
            assertEquals(RouteKind.BLUETOOTH_SPEAKER, kind)
            assertNull(DefaultRouteSlot.SPEAKER.resolve(listOf(box), box.id, name).route)
            assertEquals(box, snapshot(buds, phone, buds, box).copy(bluetoothSpeaker = true).toggleTarget)
        }
    }

    @Test fun explicitHeadphoneNameOutranksSpeakerBrandHint() {
        val kind = AudioRouteClassifier.classify(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Echo 藍牙耳機")
        assertEquals(RouteKind.BLUETOOTH_HEADPHONES, kind)
    }
}
