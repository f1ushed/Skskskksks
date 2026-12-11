package com.example.swallkickers

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class SoundManager {

    private val sampleRate = 44100
    var isMuted: Boolean = false

    private val jumpPcm: ShortArray
    private val flipPcm: ShortArray
    private val springPcm: ShortArray
    private val crackPcm: ShortArray
    private val gameOverPcm: ShortArray

    init {
        jumpPcm = generateSweep(startFreq = 260.0, endFreq = 620.0, durationMs = 110, waveType = WaveType.SQUARE)
        flipPcm = generateSweep(startFreq = 440.0, endFreq = 980.0, durationMs = 130, waveType = WaveType.TRIANGLE)
        springPcm = generateSweep(startFreq = 300.0, endFreq = 1250.0, durationMs = 220, waveType = WaveType.SINE)
        crackPcm = generateNoise(durationMs = 140)
        gameOverPcm = generateSweep(startFreq = 380.0, endFreq = 85.0, durationMs = 420, waveType = WaveType.SAWTOOTH)
    }

    private enum class WaveType {
        SINE, SQUARE, TRIANGLE, SAWTOOTH
    }

    private fun generateSweep(
        startFreq: Double,
        endFreq: Double,
        durationMs: Int,
        waveType: WaveType
    ): ShortArray {
        val numSamples = (sampleRate * (durationMs / 1000.0)).toInt()
        val buffer = ShortArray(numSamples)
        var phase = 0.0

        for (i in 0 until numSamples) {
            val progress = i.toDouble() / numSamples
            val currentFreq = startFreq + (endFreq - startFreq) * progress
            val phaseIncrement = (2.0 * PI * currentFreq) / sampleRate
            phase += phaseIncrement

            val envelope = (1.0 - progress).coerceIn(0.0, 1.0)
            val rawSample = when (waveType) {
                WaveType.SINE -> sin(phase)
                WaveType.SQUARE -> if (sin(phase) >= 0) 0.6 else -0.6
                WaveType.TRIANGLE -> (2.0 / PI) * kotlin.math.asin(sin(phase))
                WaveType.SAWTOOTH -> 2.0 * (phase / (2.0 * PI) - kotlin.math.floor(0.5 + phase / (2.0 * PI)))
            }

            buffer[i] = (rawSample * envelope * 0.35 * Short.MAX_VALUE).toInt().toShort()
        }
        return buffer
    }

    private fun generateNoise(durationMs: Int): ShortArray {
        val numSamples = (sampleRate * (durationMs / 1000.0)).toInt()
        val buffer = ShortArray(numSamples)
        for (i in 0 until numSamples) {
            val progress = i.toDouble() / numSamples
            val envelope = (1.0 - progress) * (1.0 - progress)
            val noise = Random.nextDouble(-1.0, 1.0)
            buffer[i] = (noise * envelope * 0.4 * Short.MAX_VALUE).toInt().toShort()
        }
        return buffer
    }

    fun playJump() = playPcm(jumpPcm)
    fun playFlip() = playPcm(flipPcm)
    fun playSpring() = playPcm(springPcm)
    fun playCrack() = playPcm(crackPcm)
    fun playGameOver() = playPcm(gameOverPcm)

    private fun playPcm(data: ShortArray) {
        if (isMuted) return
        Thread {
            try {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioContentType())
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(data.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(data, 0, data.size)
                track.play()
                Thread.sleep((data.size * 1000L / sampleRate) + 30L)
                track.release()
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun AudioContentType(): Int = AudioAttributes.CONTENT_TYPE_SONIFICATION
}
