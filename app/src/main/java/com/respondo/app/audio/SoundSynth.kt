package com.respondo.app.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Built-in alarm tones, synthesised as seamless loops at whatever sample rate / channel count the output accepts. */
object SoundSynth {
    data class Builtin(val id: String, val label: String, val description: String)

    val all = listOf(
        Builtin("siren", "Siren", "Rising and falling sweep"),
        Builtin("pulse", "Pulse", "Sharp double beeps"),
        Builtin("sonar", "Sonar", "Decaying ping"),
        Builtin("digital", "Digital", "Rapid alternating chirps"),
    )

    private const val AMP = 0.85 * 32767

    /** Interleaved 16-bit PCM. */
    fun build(id: String, rate: Int, channels: Int): ShortArray {
        val mono = when (id) {
            "pulse" -> pulse(rate)
            "sonar" -> sonar(rate)
            "digital" -> digital(rate)
            else -> siren(rate)
        }
        if (channels == 1) return mono
        return ShortArray(mono.size * channels) { mono[it / channels] }
    }

    private fun gen(seconds: Double, rate: Int, f: (Double) -> Double): ShortArray {
        val n = (seconds * rate).toInt()
        return ShortArray(n) { i -> (f(i.toDouble() / rate) * AMP).toInt().toShort() }
    }

    private fun tone(freq: Double, t: Double, fade: Double, len: Double): Double {
        val env = minOf(1.0, t / fade, (len - t) / fade).coerceAtLeast(0.0)
        return sin(2 * PI * freq * t) * env
    }

    // phase = integral of f(t) = 900 + 350 sin(pi t); integer cycles over 2 s => seamless loop at any rate
    private fun siren(rate: Int) = gen(2.0, rate) { t -> sin(2 * PI * (900 * t) - 2 * 350 * (cos(PI * t) - 1)) }

    private fun pulse(rate: Int) = gen(1.0, rate) { t ->
        val local = t % 0.5
        if (local < 0.25) tone(1000.0, local, 0.005, 0.25) else 0.0
    }

    private fun sonar(rate: Int) = gen(2.0, rate) { t -> sin(2 * PI * 880 * t) * exp(-3.0 * t) * minOf(1.0, t / 0.005) }

    private fun digital(rate: Int) = gen(1.2, rate) { t ->
        val step = (t / 0.1).toInt()
        if (step < 4) tone(if (step % 2 == 0) 700.0 else 1000.0, t - step * 0.1, 0.004, 0.1) else 0.0
    }
}
