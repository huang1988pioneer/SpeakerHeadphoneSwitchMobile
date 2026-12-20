package com.huang1988pioneer.speakerheadphoneswitchmobile

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class PreviewToneTest {
    @Test fun verificationWindowIsSilentAndChimeIsShortWithNoClicks() {
        val audio = PreviewTone.samples()
        val rate = PreviewTone.rate
        assertTrue(audio.size <= rate)
        assertTrue(audio.take(rate / 4).all { it == 0.toShort() })
        assertTrue(audio.maxOf { abs(it.toInt()) } in 1000..5000)
        assertEquals(0, audio.last().toInt())
        assertTrue(audio.indices.drop(1).all { abs(audio[it] - audio[it - 1]) < 600 })
    }
}
