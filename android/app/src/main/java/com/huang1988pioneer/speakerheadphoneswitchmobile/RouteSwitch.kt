package com.huang1988pioneer.speakerheadphoneswitchmobile

internal enum class SwitchResult { COMPLETED, STOPPED, RESTORED, UNCONFIRMED }

/** Only restore gain after observing playback on the intended output. */
internal fun switchOutput(
    original: AudioRoute?,
    target: AudioRoute,
    previous: Int,
    level: Int,
    writeVolume: (Int) -> Boolean,
    route: (AudioRoute) -> Boolean,
    confirmed: (AudioRoute) -> Boolean,
    beforeGain: () -> Unit = {},
): SwitchResult {
    if (!writeVolume(0)) return SwitchResult.STOPPED
    if (route(target) && confirmed(target)) {
        beforeGain()
        // The output can change while the progress callback refreshes device state.
        if (confirmed(target) && writeVolume(level) && confirmed(target)) return SwitchResult.COMPLETED
    }

    if (!writeVolume(0) || original == null || !route(original) || !confirmed(original)) {
        return SwitchResult.UNCONFIRMED
    }
    if (writeVolume(previous) && confirmed(original)) return SwitchResult.RESTORED
    writeVolume(0)
    return SwitchResult.UNCONFIRMED
}
