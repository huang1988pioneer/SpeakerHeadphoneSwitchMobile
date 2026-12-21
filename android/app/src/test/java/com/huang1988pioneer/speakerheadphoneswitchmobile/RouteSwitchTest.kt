package com.huang1988pioneer.speakerheadphoneswitchmobile

import org.junit.Assert.*
import org.junit.Test

class RouteSwitchTest {
    private val phone = AudioRoute("phone", "Pixel", RouteKind.SPEAKER, 2)
    private val buds = AudioRoute("buds", "AirPods Pro", RouteKind.BLUETOOTH_HEADPHONES, 8)

    @Test fun acceptingAPreferenceWithoutPlaybackConfirmationRestoresTheOriginalOutput() {
        var active = phone
        var volume = 21
        val result = switchOutput(phone, buds, 21, 55,
            writeVolume = { volume = it; true },
            route = { active = it; true },
            confirmed = { it == phone },
        )
        assertEquals(SwitchResult.RESTORED, result)
        assertEquals(phone, active)
        assertEquals(21, volume)
    }

    @Test fun refusesToMoveWhenMutingFails() {
        var active = phone
        val result = switchOutput(phone, buds, 21, 55,
            writeVolume = { false }, route = { active = it; true }, confirmed = { it == active })
        assertEquals(SwitchResult.STOPPED, result)
        assertEquals(phone, active)
    }

    @Test fun lossDuringVolumeRestoreLeavesOutputSilent() {
        var volume = 33
        var active: AudioRoute? = phone
        val result = switchOutput(phone, buds, 33, 70,
            writeVolume = { volume = it; if (it > 0) active = null; true },
            route = { active = it; true }, confirmed = { it == active })
        assertEquals(SwitchResult.UNCONFIRMED, result)
        assertEquals(0, volume)
    }

    @Test fun targetAtZeroIsAValidSwitch() {
        var volume = 33
        var active = phone
        val result = switchOutput(phone, buds, 33, 0,
            writeVolume = { volume = it; true }, route = { active = it; true }, confirmed = { it == active })
        assertEquals(SwitchResult.COMPLETED, result)
        assertEquals(buds, active)
        assertEquals(0, volume)
    }

    @Test fun disconnectDuringProgressUpdateNeverAppliesHeadphoneLevelToPhone() {
        var active = phone
        val writes = mutableListOf<Pair<AudioRoute, Int>>()
        val result = switchOutput(phone, buds, 21, 75,
            writeVolume = { writes.add(active to it); true },
            route = { active = it; true },
            confirmed = { active == it },
            beforeGain = { active = phone },
        )
        assertEquals(SwitchResult.RESTORED, result)
        assertEquals(listOf(phone to 21), writes.filter { it.second > 0 })
    }
}
