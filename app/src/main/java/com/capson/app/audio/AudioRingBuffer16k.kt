package com.capson.app.audio

/**
 * Bounded circular float32 buffer storing the most recent N seconds of 16 kHz mono audio
 * (~960 KB for 15 seconds) so Milestone 4 can backfill speech captured during model download.
 */
class AudioRingBuffer16k(
    capacitySeconds: Int = 15,
    sampleRateHz: Int = 16_000
) {
    val capacitySamples = (capacitySeconds * sampleRateHz).coerceAtLeast(sampleRateHz)
    private val buffer = FloatArray(capacitySamples)
    private var writePos = 0
    private var totalWritten = 0L

    @Synchronized
    fun append(samples: FloatArray, length: Int = samples.size) {
        val count = length.coerceAtMost(samples.size)
        for (i in 0 until count) {
            buffer[writePos] = samples[i]
            writePos = (writePos + 1) % capacitySamples
        }
        totalWritten += count.toLong()
    }

    @Synchronized
    fun clear() {
        writePos = 0
        totalWritten = 0L
    }

    @Synchronized
    fun sizeSamples(): Int = totalWritten.coerceAtMost(capacitySamples.toLong()).toInt()

    @Synchronized
    fun bufferedSeconds(sampleRateHz: Int = 16_000): Float =
        sizeSamples().toFloat() / sampleRateHz.toFloat()

    @Synchronized
    fun snapshot(): FloatArray {
        val count = sizeSamples()
        if (count == 0) return FloatArray(0)
        val out = FloatArray(count)
        if (totalWritten < capacitySamples) {
            System.arraycopy(buffer, 0, out, 0, count)
        } else {
            val tailLen = capacitySamples - writePos
            System.arraycopy(buffer, writePos, out, 0, tailLen)
            if (writePos > 0) {
                System.arraycopy(buffer, 0, out, tailLen, writePos)
            }
        }
        return out
    }
}
