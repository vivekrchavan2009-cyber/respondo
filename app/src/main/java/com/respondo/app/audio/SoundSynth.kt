package com.respondo.app.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Built-in alarm tones, synthesised as seamless loops (no bundled audio files). */
object SoundSynth {
    const val SAMPLE_RATE = 44100

    data class Builtin(val id: String, val label: String, val description: String)

    val all = listOf(
        Builtin("siren", "Siren", "Rising and falling sweep"),
        Builtin("pulse", "Pulse", "Sharp double beeps"),
        Builtin("sonar", "Sonar", "Decaying ping"),
        Builtin("digital", "Digital", "Rapid alternating chirps"),
    )

    private fun frames(seconds: Double) = (seconds * SAMPLE_RATE).toInt()
    private const val AMP = 0.85 * 32767

    fun build(id: String): ShortArray = when (id) {
        "pulse" -> pulse()
        "sonar" -> sonar()
        "digital" -> digital()
        else -> siren()
    }

    private fun siren(): ShortArray {
        val n = frames(2.0)
        return ShortArray(n) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            // phase = integral of f(t) = 900 + 350 sin(pi t); integer cycles over 2 s => seamless loop
            val phase = 2 * PI * (900 * t) - 2 * 350 * (cos(PI * t) - 1)
            (sin(phase) * AMP).toInt().toShort()
        }
    }

    private fun tone(freq: Double, t: Double, fade: Double, len: Double): Double {
        val env = minOf(1.0, t / fade, (len - t) / fade).coerceAtLeast(0.0)
        return sin(2 * PI * freq * t) * env
    }

    private fun pulse(): ShortArray {
        val n = frames(1.0)
        return ShortArray(n) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val local = t % 0.5
            val v = if (local < 0.25) tone(1000.0, local, 0.005, 0.25) else 0.0
            (v * AMP).toInt().toShort()
        }
    }

    private fun sonar(): ShortArray {
        val n = frames(2.0)
        return ShortArray(n) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val v = sin(2 * PI * 880 * t) * exp(-3.0 * t) * minOf(1.0, t / 0.005)
            (v * AMP).toInt().toShort()
        }
    }

    private fun digital(): ShortArray {
        val n = frames(1.2)
        return ShortArray(n) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val step = (t / 0.1).toInt()
            val v = if (step < 4) tone(if (step % 2 == 0) 700.0 else 1000.0, t - step * 0.1, 0.004, 0.1) else 0.0
            (v * AMP).toInt().toShort()
        }
    }
}
