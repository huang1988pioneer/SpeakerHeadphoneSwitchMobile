package com.huang1988pioneer.speakerheadphoneswitchmobile

import kotlin.math.PI
import kotlin.math.sin

/** Two soft notes. The player verifies the output during the silent lead-in. */
internal object PreviewTone {
    const val rate = 44_100
    const val leadFrames = rate * 3 / 10

    fun samples(): ShortArray {
        val length = rate / 5
        val pause = rate / 20
        val buffer = ShortArray(leadFrames + 2 * length + pause)
        for ((index, hz) in listOf(440, 660).withIndex()) {
            val offset = leadFrames + index * (length + pause)
            for (i in 0 until length) {
                val envelope = sin(PI * i / (length - 1))
                buffer[offset + i] = (3600 * envelope * envelope * sin(2 * PI * hz * i / rate)).toInt().toShort()
            }
        }
        return buffer
    }
}
