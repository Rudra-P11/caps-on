package com.capson.app.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.capson.app.audio.AsrPreferencesRepository
import com.capson.app.audio.SoftVoiceGainProcessor
import com.capson.app.models.CoreModelAssets
import com.capson.app.models.MilestoneRegistry
import com.capson.app.nativebridge.LidDetectResult
import com.capson.app.nativebridge.TinyAsrNative
import kotlin.math.min

data class MediaAudioTrackInfo(
    val trackIndex: Int,
    val mime: String,
    val codecLabel: String,
    val languageTag: String?,
    val sampleRateHz: Int,
    val channelCount: Int,
    val decoderSupported: Boolean
) {
    val summaryLabel: String
        get() = buildString {
            append("Track ${trackIndex + 1} • $codecLabel")
            if (!languageTag.isNullOrBlank() && !languageTag.equals("und", ignoreCase = true)) {
                append(" (${MilestoneRegistry.displayNameForLanguage(languageTag)})")
            }
            if (sampleRateHz > 0) {
                append(" • ${sampleRateHz / 1000}kHz")
            }
            if (channelCount > 2) {
                append(" • ${channelCount}ch")
            }
            if (!decoderSupported) {
                append(" [Unsupported by device decoder]")
            }
        }
}

data class MediaInspectionResult(
    val uri: Uri,
    val displayTitle: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val hasVideo: Boolean,
    val videoWidth: Int,
    val videoHeight: Int,
    val audioTracks: List<MediaAudioTrackInfo>,
    val errorMessage: String? = null
) {
    val firstSupportedTrack: MediaAudioTrackInfo?
        get() = audioTracks.firstOrNull { it.decoderSupported }

    val hasSupportedAudioTrack: Boolean
        get() = firstSupportedTrack != null
}

/**
 * Inspects, scans for spoken language using TinyLID + Silero VAD, and decodes selected audio tracks
 * from local videos/movies/audio URIs into bounded 16 kHz mono float32 chunks using native Android MediaCodec.
 */
object MediaAudioDecoder {

    private const val TIMEOUT_US = 10_000L
    private const val CHUNK_EMIT_SAMPLES = 32_000 // ~2.0 s of 16 kHz mono float32 per JNI push
    private const val LID_TARGET_SPEECH_SAMPLES = 160_000 // 10 s of speech for robust TinyLID vote

    fun inspectMedia(context: Context, uri: Uri): MediaInspectionResult {
        var fileName = "Selected Media"
        var fileSizeBytes = 0L

        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) {
                            cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { fileName = it }
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            fileSizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }
        }

        var title = MultiChannelPcmResampler16k.stripExtension(fileName)
        var durationMs = 0L
        var hasVideo = false
        var videoW = 0
        var videoH = 0

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let {
                durationMs = it
            }
            hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            videoW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            videoH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let {
                title = it
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever.release() }
        }

        val extractor = MediaExtractor()
        val audioTracks = ArrayList<MediaAudioTrackInfo>()
        try {
            extractor.setDataSource(context, uri, null)
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!hasVideo && mime.startsWith("video/")) {
                    hasVideo = true
                }
                if (!mime.startsWith("audio/")) continue

                val lang = runCatching { format.getString(MediaFormat.KEY_LANGUAGE) }.getOrNull()
                val rate = runCatching { format.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(0)
                val channels = runCatching { format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(0)
                if (durationMs <= 0L) {
                    runCatching {
                        val us = format.getLong(MediaFormat.KEY_DURATION)
                        if (us > 0L) durationMs = us / 1000L
                    }
                }
                val decoderName = runCatching { codecList.findDecoderForFormat(format) }.getOrNull()
                audioTracks.add(
                    MediaAudioTrackInfo(
                        trackIndex = i,
                        mime = mime,
                        codecLabel = MultiChannelPcmResampler16k.friendlyCodecName(mime),
                        languageTag = lang,
                        sampleRateHz = rate,
                        channelCount = channels,
                        decoderSupported = decoderName != null
                    )
                )
            }
        } catch (t: Throwable) {
            return MediaInspectionResult(
                uri = uri,
                displayTitle = title,
                fileName = fileName,
                fileSizeBytes = fileSizeBytes,
                durationMs = durationMs,
                hasVideo = hasVideo,
                videoWidth = videoW,
                videoHeight = videoH,
                audioTracks = emptyList(),
                errorMessage = "Could not open media file: ${t.message ?: t.javaClass.simpleName}"
            )
        } finally {
            runCatching { extractor.release() }
        }

        val trackError = when {
            audioTracks.isEmpty() -> "No audio stream found in this file."
            audioTracks.none { it.decoderSupported } -> {
                val codecs = audioTracks.joinToString(", ") { it.codecLabel }
                "This device's built-in media decoder does not support $codecs. Convert the audio track to AAC/MP3/Opus or pick a file with a standard audio track."
            }
            else -> null
        }

        return MediaInspectionResult(
            uri = uri,
            displayTitle = title,
            fileName = fileName,
            fileSizeBytes = fileSizeBytes,
            durationMs = durationMs,
            hasVideo = hasVideo,
            videoWidth = videoW,
            videoHeight = videoH,
            audioTracks = audioTracks,
            errorMessage = trackError
        )
    }

    /**
     * Scans speech segments across the media timeline (skipping silent logos/music intros)
     * and runs TinyLID to detect the primary spoken language.
     */
    fun detectMediaLanguage(
        context: Context,
        uri: Uri,
        trackIndex: Int,
        durationMs: Long,
        isCancelled: () -> Boolean
    ): LidDetectResult {
        val corePaths = CoreModelAssets.ensureExtracted(context)
        val vadHandle = TinyAsrNative.createVadSession(corePaths.vadFile.absolutePath)
        val lidHandle = TinyAsrNative.createLidModel(
            lidPath = corePaths.lidFile.absolutePath,
            vadPath = corePaths.vadFile.absolutePath,
            threads = 2
        )
        if (lidHandle == 0L) {
            if (vadHandle != 0L) TinyAsrNative.destroyVadSession(vadHandle)
            return LidDetectResult(ok = false, errorMessage = "TinyLID unavailable")
        }

        try {
            AsrPreferencesRepository.ensureLoaded(context.applicationContext)
            val gainProcessor = SoftVoiceGainProcessor()
            val sensitivity = AsrPreferencesRepository.settings.value.voiceSensitivity
            val collectedSpeech = ArrayList<Float>(LID_TARGET_SPEECH_SAMPLES)
            val vadAccum = FloatArray(TinyAsrNative.VAD_CHUNK_SAMPLES)
            var vadPos = 0

            val probeWindowsMs = buildList {
                if (durationMs <= 0L) {
                    add(0L to 45_000L)
                } else {
                    val windows = listOf(5_000L, 45_000L, 110_000L, (durationMs / 3L), (durationMs / 2L))
                        .map { it.coerceIn(0L, (durationMs - 10_000L).coerceAtLeast(0L)) }
                        .distinct()
                    for (startMs in windows) {
                        add(startMs to min(startMs + 22_000L, durationMs))
                    }
                    if (isEmpty()) add(0L to durationMs)
                }
            }

            for ((startMs, endMs) in probeWindowsMs) {
                if (isCancelled() || collectedSpeech.size >= LID_TARGET_SPEECH_SAMPLES) break
                gainProcessor.reset()
                decodeRange(
                    context = context,
                    uri = uri,
                    trackIndex = trackIndex,
                    startTimeMs = startMs,
                    endTimeMs = endMs,
                    isCancelled = isCancelled
                ) { rawChunk16k, _ ->
                    if (collectedSpeech.size >= LID_TARGET_SPEECH_SAMPLES) return@decodeRange false
                    val chunk16k = gainProcessor.processChunked(rawChunk16k, sensitivity)
                    if (vadHandle == 0L) {
                        for (s in chunk16k) {
                            collectedSpeech.add(s)
                            if (collectedSpeech.size >= LID_TARGET_SPEECH_SAMPLES) break
                        }
                    } else {
                        var activeSpeechInWindow = false
                        val windowStart = vadPos
                        for (s in chunk16k) {
                            vadAccum[vadPos++] = s
                            if (vadPos == TinyAsrNative.VAD_CHUNK_SAMPLES) {
                                val prob = TinyAsrNative.processVadChunk(vadHandle, vadAccum)
                                if (prob >= 0.20f) {
                                    activeSpeechInWindow = true
                                }
                                if (activeSpeechInWindow) {
                                    for (v in vadAccum) {
                                        collectedSpeech.add(v)
                                        if (collectedSpeech.size >= LID_TARGET_SPEECH_SAMPLES) break
                                    }
                                }
                                vadPos = 0
                                if (collectedSpeech.size >= LID_TARGET_SPEECH_SAMPLES) break
                            }
                        }
                        if (windowStart > 0 && vadPos > windowStart && activeSpeechInWindow) {
                            for (idx in windowStart until vadPos) {
                                if (collectedSpeech.size >= LID_TARGET_SPEECH_SAMPLES) break
                                collectedSpeech.add(vadAccum[idx])
                            }
                        }
                    }
                    collectedSpeech.size < LID_TARGET_SPEECH_SAMPLES
                }
            }

            if (collectedSpeech.size < 8_000) {
                // Fallback: collect from opening 30 seconds directly even if quiet/musical.
                gainProcessor.reset()
                decodeRange(
                    context = context,
                    uri = uri,
                    trackIndex = trackIndex,
                    startTimeMs = 0L,
                    endTimeMs = if (durationMs > 0L) min(30_000L, durationMs) else 30_000L,
                    isCancelled = isCancelled
                ) { rawChunk16k, _ ->
                    val chunk16k = gainProcessor.processChunked(rawChunk16k, sensitivity)
                    for (s in chunk16k) {
                        collectedSpeech.add(s)
                        if (collectedSpeech.size >= LID_TARGET_SPEECH_SAMPLES) break
                    }
                    collectedSpeech.size < LID_TARGET_SPEECH_SAMPLES
                }
            }

            if (collectedSpeech.size < 4_000) {
                return LidDetectResult(ok = false, noSpeech = true, errorMessage = "Not enough audible dialogue detected")
            }

            val pcmArray = FloatArray(collectedSpeech.size) { collectedSpeech[it] }
            return TinyAsrNative.detectLanguage(
                handle = lidHandle,
                audio16k = pcmArray,
                candidatesCsv = MilestoneRegistry.allCandidateCodesCsv
            )
        } finally {
            TinyAsrNative.destroyLidModel(lidHandle)
            if (vadHandle != 0L) TinyAsrNative.destroyVadSession(vadHandle)
        }
    }

    /**
     * Decodes an entire media audio track sequentially into 16 kHz mono float32 chunks,
     * invoking [onChunk16k] for each bounded chunk (~2 seconds).
     */
    fun decodeAudioTrackStream(
        context: Context,
        uri: Uri,
        trackIndex: Int,
        isCancelled: () -> Boolean,
        onChunk16k: (samples16k: FloatArray, decodedPositionMs: Long) -> Boolean
    ) {
        AsrPreferencesRepository.ensureLoaded(context.applicationContext)
        val gainProcessor = SoftVoiceGainProcessor()
        val sensitivity = AsrPreferencesRepository.settings.value.voiceSensitivity
        decodeRange(
            context = context,
            uri = uri,
            trackIndex = trackIndex,
            startTimeMs = 0L,
            endTimeMs = Long.MAX_VALUE,
            isCancelled = isCancelled,
            onChunk16k = { rawChunk16k, posMs ->
                val boosted = gainProcessor.processChunked(rawChunk16k, sensitivity)
                onChunk16k(boosted, posMs)
            }
        )
    }

    private fun decodeRange(
        context: Context,
        uri: Uri,
        trackIndex: Int,
        startTimeMs: Long,
        endTimeMs: Long,
        isCancelled: () -> Boolean,
        onChunk16k: (samples16k: FloatArray, decodedPositionMs: Long) -> Boolean
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        val accumulator = ArrayList<Float>(CHUNK_EMIT_SAMPLES + 4096)
        var lastPtsMs = startTimeMs

        try {
            extractor.setDataSource(context, uri, null)
            require(trackIndex in 0 until extractor.trackCount) { "Invalid audio track index $trackIndex" }
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: error("Selected track $trackIndex has no MIME type")
            extractor.selectTrack(trackIndex)
            if (startTimeMs > 0L) {
                extractor.seekTo(startTimeMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val initialRate = runCatching { format.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(48_000)
            val initialCh = runCatching { format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2)
            val initialEnc = runCatching { format.getInteger(MediaFormat.KEY_PCM_ENCODING) }
                .getOrDefault(AudioFormat.ENCODING_PCM_16BIT)
            val resampler = MultiChannelPcmResampler16k(initialRate, initialCh, initialEnc)

            val codecName = MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format)
            val c = if (codecName != null) {
                MediaCodec.createByCodecName(codecName)
            } else {
                MediaCodec.createDecoderByType(mime)
            }
            codec = c
            c.configure(format, null, null, 0)
            c.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var continueReading = true

            while (!outputDone && continueReading && !isCancelled()) {
                if (!inputDone) {
                    val inIdx = c.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inputBuf = c.getInputBuffer(inIdx)
                        if (inputBuf != null) {
                            val sampleSize = extractor.readSampleData(inputBuf, 0)
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleSize < 0 || (endTimeMs < Long.MAX_VALUE && sampleTimeUs > endTimeMs * 1000L)) {
                                c.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                c.queueInputBuffer(
                                    inIdx,
                                    0,
                                    sampleSize,
                                    sampleTimeUs.coerceAtLeast(0L),
                                    0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = c.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = c.outputFormat
                        val r = runCatching { outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(initialRate)
                        val ch = runCatching { outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(initialCh)
                        val enc = runCatching { outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) }
                            .getOrDefault(AudioFormat.ENCODING_PCM_16BIT)
                        resampler.updateFormat(r, ch, enc)
                    }
                    outIdx >= 0 -> {
                        val outBuf = c.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val rawBytes = ByteArray(bufferInfo.size)
                            outBuf.get(rawBytes)
                            lastPtsMs = (bufferInfo.presentationTimeUs / 1000L).coerceAtLeast(0L)

                            val samples16k = resampler.processBytes(rawBytes, rawBytes.size)
                            if (samples16k.isNotEmpty()) {
                                for (s in samples16k) {
                                    accumulator.add(s)
                                }
                                if (accumulator.size >= CHUNK_EMIT_SAMPLES) {
                                    val chunk = FloatArray(accumulator.size) { accumulator[it] }
                                    accumulator.clear()
                                    continueReading = onChunk16k(chunk, lastPtsMs)
                                }
                            }
                        }
                        c.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (continueReading && !isCancelled() && accumulator.isNotEmpty()) {
                val tailChunk = FloatArray(accumulator.size) { accumulator[it] }
                accumulator.clear()
                onChunk16k(tailChunk, lastPtsMs)
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
