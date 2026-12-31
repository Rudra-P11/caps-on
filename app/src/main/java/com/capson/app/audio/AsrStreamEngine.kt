package com.capson.app.audio

import android.content.Context
import android.os.Process
import com.capson.app.models.CoreModelAssets
import com.capson.app.nativebridge.AsrStreamEvent
import com.capson.app.nativebridge.AsrWord
import com.capson.app.nativebridge.TinyAsrNative
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Dedicated background streaming ASR worker.
 * Handles model loading, 15s startup audio backfill without frame gaps, live streaming chunks,
 * mid-session language switching, and clean session teardown.
 */
class AsrStreamEngine(private val context: Context) {

    private data class TargetModelSpec(
        val tzfFile: File,
        val languageCode: String
    )

    private sealed interface Command {
        data class Activate(val spec: TargetModelSpec) : Command
        data class UnloadIfPack(val packFileName: String) : Command
        data object PauseAndFlush : Command
        data object StopAndDestroy : Command
    }

    private val commandQueue = LinkedBlockingQueue<Command>()
    private val liveAudioQueue = LinkedBlockingQueue<FloatArray>(256)

    @Volatile
    private var running = false

    @Volatile
    private var acceptLiveAudio = false

    @Volatile
    private var workerThread: Thread? = null

    private var loadedPackPath: String? = null
    private var modelsHandle: Long = 0L
    private var activeSessionLang: String? = null
    private var sessionHandle: Long = 0L

    private val committedWords = ArrayList<AsrWord>()
    private val fullTranscriptBuilder = StringBuilder()
    private var partialEventCount = 0
    private var commitEventCount = 0
    private var smoothedRtf = 0f

    @Synchronized
    fun start() {
        if (running) return
        AsrPreferencesRepository.ensureLoaded(context)
        running = true
        workerThread = thread(start = true, name = "CapsOn-AsrEngine") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            runWorkerLoop()
        }
    }

    fun activateModel(tzfFile: File, languageCode: String) {
        if (!running) start()
        commandQueue.offer(Command.Activate(TargetModelSpec(tzfFile, languageCode)))
    }

    fun unloadPack(packFileName: String) {
        if (!running) return
        acceptLiveAudio = false
        liveAudioQueue.clear()
        commandQueue.offer(Command.UnloadIfPack(packFileName))
    }

    fun enqueueLiveAudio(samples16k: FloatArray) {
        if (!acceptLiveAudio || !running || samples16k.isEmpty()) return
        if (!liveAudioQueue.offer(samples16k)) {
            // Drop oldest queued chunk if CPU falls temporarily behind so latency never balloons.
            liveAudioQueue.poll()
            liveAudioQueue.offer(samples16k)
        }
    }

    fun pauseAndFlush() {
        acceptLiveAudio = false
        liveAudioQueue.clear()
        commandQueue.offer(Command.PauseAndFlush)
    }

    @Synchronized
    fun stopAndDestroy() {
        acceptLiveAudio = false
        liveAudioQueue.clear()
        if (running) {
            running = false
            commandQueue.offer(Command.StopAndDestroy)
            workerThread?.let { t -> runCatching { t.join(1_500L) } }
            workerThread = null
        }
    }

    private fun runWorkerLoop() {
        val pcmChunkAccumulator = ArrayList<Float>(LIVE_PUSH_SAMPLES * 2)
        var lastCheckSilenceMs = 0L

        try {
            while (running) {
                when (val cmd = commandQueue.poll()) {
                    is Command.Activate -> {
                        pcmChunkAccumulator.clear()
                        handleActivate(cmd.spec)
                        continue
                    }
                    is Command.UnloadIfPack -> {
                        val expectedTzf = cmd.packFileName.removeSuffix(".gz")
                        val currentPackName = loadedPackPath?.let { File(it).name }
                        if (currentPackName == null || currentPackName == expectedTzf || currentPackName == cmd.packFileName) {
                            acceptLiveAudio = false
                            liveAudioQueue.clear()
                            pcmChunkAccumulator.clear()
                            destroySessionOnly()
                            destroyModelsOnly()
                            committedWords.clear()
                            fullTranscriptBuilder.clear()
                            partialEventCount = 0
                            commitEventCount = 0
                            smoothedRtf = 0f
                            CaptureRepository.updateCaptionState(LiveCaptionState())
                        }
                        continue
                    }
                    Command.PauseAndFlush -> {
                        flushPendingAndFinishSession(pcmChunkAccumulator)
                        continue
                    }
                    Command.StopAndDestroy -> {
                        flushPendingAndFinishSession(pcmChunkAccumulator)
                        break
                    }
                    null -> {}
                }

                if (sessionHandle != 0L) {
                    // Prevent unbounded queue lag if CPU temporarily spikes behind playback.
                    while (liveAudioQueue.size > MAX_LIVE_QUEUE_CHUNKS) {
                        liveAudioQueue.poll()
                    }
                    val audio = liveAudioQueue.poll(35L, TimeUnit.MILLISECONDS)
                    if (audio != null) {
                        val drained = ArrayList<FloatArray>(16)
                        drained.add(audio)
                        liveAudioQueue.drainTo(drained, 15)
                        for (chunk in drained) {
                            for (s in chunk) {
                                pcmChunkAccumulator.add(s)
                            }
                        }
                        if (pcmChunkAccumulator.size >= LIVE_PUSH_SAMPLES) {
                            val batch = FloatArray(pcmChunkAccumulator.size) { pcmChunkAccumulator[it] }
                            pcmChunkAccumulator.clear()
                            pushChunkToSession(batch)
                        }
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastCheckSilenceMs >= 500L) {
                            lastCheckSilenceMs = now
                            maybeExpireStaleOverlayCaption(now)
                        }
                    }
                } else {
                    val cmd = commandQueue.poll(120L, TimeUnit.MILLISECONDS)
                    if (cmd is Command.Activate) {
                        pcmChunkAccumulator.clear()
                        handleActivate(cmd.spec)
                    } else if (cmd is Command.StopAndDestroy) {
                        break
                    }
                }
            }
        } finally {
            destroySessionOnly()
            destroyModelsOnly()
        }
    }

    private fun handleActivate(spec: TargetModelSpec) {
        val samePack = loadedPackPath == spec.tzfFile.absolutePath && modelsHandle != 0L
        val sameLang = activeSessionLang.equals(spec.languageCode, ignoreCase = true) && sessionHandle != 0L
        if (samePack && sameLang) {
            return
        }

        val prefs = AsrPreferencesRepository.settings.value
        val needsInitialBackfill = sessionHandle == 0L && committedWords.isEmpty()

        // Close any previous open session first so committed words flush cleanly.
        if (sessionHandle != 0L) {
            val finishRes = TinyAsrNative.finishAsrSession(sessionHandle)
            if (finishRes.ok) {
                applyEvents(finishRes.events, fromFinish = true)
            }
            destroySessionOnly()
        }

        if (!samePack) {
            destroyModelsOnly()
            CaptureRepository.updateCaptionState(
                CaptureRepository.state.value.captionState.copy(
                    isEngineLoadingModel = true,
                    asrError = null
                )
            )

            val corePaths = CoreModelAssets.ensureExtracted(context)
            val paraPath = if (prefs.useParagraphFormatting) corePaths.paraFile.absolutePath else ""
            val loadRes = TinyAsrNative.loadAsrModels(
                tzfPath = spec.tzfFile.absolutePath,
                vadPath = corePaths.vadFile.absolutePath,
                paraPath = paraPath,
                threads = prefs.cpuThreads
            )
            if (!loadRes.ok || loadRes.handle == 0L) {
                CaptureRepository.updateCaptionState(
                    CaptureRepository.state.value.captionState.copy(
                        isEngineLoadingModel = false,
                        asrError = loadRes.errorMessage ?: "Failed to load ASR model"
                    )
                )
                return
            }
            modelsHandle = loadRes.handle
            loadedPackPath = spec.tzfFile.absolutePath
        }

        val sessionRes = TinyAsrNative.createAsrSession(
            modelsHandle = modelsHandle,
            lang = spec.languageCode,
            beam = prefs.beamWidth,
            lowCpu = prefs.lowCpuMode
        )
        if (!sessionRes.ok || sessionRes.handle == 0L) {
            CaptureRepository.updateCaptionState(
                CaptureRepository.state.value.captionState.copy(
                    isEngineLoadingModel = false,
                    asrError = sessionRes.errorMessage ?: "Failed to create ASR session"
                )
            )
            return
        }

        sessionHandle = sessionRes.handle
        activeSessionLang = sessionRes.resolvedLang

        // Snapshot recent buffered audio: only perform multi-second backfill when a model took >1.5s to obtain/load.
        liveAudioQueue.clear()
        val rawSnapshot: FloatArray = synchronized(CaptureRepository.ringBuffer16k) {
            acceptLiveAudio = true
            if (needsInitialBackfill) CaptureRepository.ringBuffer16k.snapshot() else FloatArray(0)
        }
        val bufferedSnapshot: FloatArray = when {
            rawSnapshot.size > MAX_BACKFILL_SAMPLES ->
                rawSnapshot.copyOfRange(rawSnapshot.size - MAX_BACKFILL_SAMPLES, rawSnapshot.size)
            rawSnapshot.size in (LIVE_PUSH_SAMPLES until INITIAL_LOAD_ONLY_SKIP_SAMPLES) ->
                // Normal startup model-load jitter (<1.0s): keep at most last 0.6s so live audio starts cleanly.
                rawSnapshot.copyOfRange((rawSnapshot.size - 9_600).coerceAtLeast(0), rawSnapshot.size)
            else -> rawSnapshot
        }

        CaptureRepository.updateCaptionState(
            CaptureRepository.state.value.captionState.copy(
                isEngineLoadingModel = false,
                isBackfillingBuffer = bufferedSnapshot.size >= 24_000,
                activeAsrModelPack = spec.tzfFile.name,
                activeAsrLanguage = sessionRes.resolvedLang,
                asrError = null
            )
        )

        if (bufferedSnapshot.size >= LIVE_PUSH_SAMPLES) {
            var offset = 0
            while (offset < bufferedSnapshot.size && running && commandQueue.isEmpty()) {
                val end = (offset + BACKFILL_STEP_SAMPLES).coerceAtMost(bufferedSnapshot.size)
                val slice = bufferedSnapshot.copyOfRange(offset, end)
                pushChunkToSession(slice)
                offset = end
            }
        }

        CaptureRepository.updateCaptionState(
            CaptureRepository.state.value.captionState.copy(
                isBackfillingBuffer = false
            )
        )
    }

    private fun pushChunkToSession(pcm16k: FloatArray) {
        val handle = sessionHandle
        if (handle == 0L) return
        val res = TinyAsrNative.pushAsrAudio(handle, pcm16k)
        val audioMs = (pcm16k.size * 1000f) / 16_000f
        if (audioMs > 0f && res.elapsedMs > 0L) {
            val instantRtf = res.elapsedMs.toFloat() / audioMs
            smoothedRtf = if (smoothedRtf <= 0f) instantRtf else (smoothedRtf * 0.7f) + (instantRtf * 0.3f)
        }
        if (res.ok) {
            applyEvents(res.events, fromFinish = false)
        } else if (res.errorMessage != null) {
            CaptureRepository.updateCaptionState(
                CaptureRepository.state.value.captionState.copy(asrError = res.errorMessage)
            )
        }
    }

    private fun flushPendingAndFinishSession(pending: ArrayList<Float>) {
        if (sessionHandle != 0L) {
            if (pending.isNotEmpty()) {
                val rest = FloatArray(pending.size) { pending[it] }
                pending.clear()
                pushChunkToSession(rest)
            }
            val finishRes = TinyAsrNative.finishAsrSession(sessionHandle)
            if (finishRes.ok) {
                applyEvents(finishRes.events, fromFinish = true)
            }
            destroySessionOnly()
        } else {
            pending.clear()
        }
    }

    private fun applyEvents(events: List<AsrStreamEvent>, fromFinish: Boolean) {
        if (events.isEmpty() && !fromFinish) return

        var committedChanged = false
        var partialOpenText = CaptureRepository.state.value.captionState.partialOpenText
        var partialTailText = CaptureRepository.state.value.captionState.partialTailText
        var sawUpdate = false

        for (ev in events) {
            when (ev) {
                is AsrStreamEvent.Commit -> {
                    if (ev.words.isNotEmpty()) {
                        committedWords.addAll(ev.words)
                        CaptionWordFormatter.appendWords(fullTranscriptBuilder, ev.words)
                        commitEventCount++
                        committedChanged = true
                        sawUpdate = true
                    }
                }
                is AsrStreamEvent.Replace -> {
                    committedWords.clear()
                    committedWords.addAll(ev.words)
                    fullTranscriptBuilder.clear()
                    CaptionWordFormatter.appendWords(fullTranscriptBuilder, ev.words)
                    commitEventCount++
                    committedChanged = true
                    sawUpdate = true
                }
                is AsrStreamEvent.Partial -> {
                    partialOpenText = CaptionWordFormatter.formatWords(ev.open)
                    partialTailText = CaptionWordFormatter.formatWords(ev.tail)
                    if (partialOpenText.isNotEmpty() || partialTailText.isNotEmpty()) {
                        partialEventCount++
                    }
                    sawUpdate = true
                }
                is AsrStreamEvent.Eou -> {}
            }
        }

        if (fromFinish) {
            partialOpenText = ""
            partialTailText = ""
            sawUpdate = true
        }

        if (!sawUpdate) return

        val showProvisional = AsrPreferencesRepository.settings.value.showProvisionalCaptions
        val fullText = fullTranscriptBuilder.toString().trim()
        val committedTail = CaptionWordFormatter.tailWindow(fullText, maxChars = 160)

        CaptureRepository.updateCaptionState(
            CaptureRepository.state.value.captionState.copy(
                committedTailText = committedTail,
                partialOpenText = if (showProvisional) partialOpenText else "",
                partialTailText = if (showProvisional) partialTailText else "",
                fullTranscriptText = fullText,
                committedWordCount = committedWords.size,
                partialEventCount = partialEventCount,
                commitEventCount = commitEventCount,
                lastPushRtf = smoothedRtf,
                lastCaptionUpdateMs = System.currentTimeMillis(),
                asrError = null
            )
        )
    }

    private fun maybeExpireStaleOverlayCaption(nowMs: Long) {
        val clearSec = AsrPreferencesRepository.settings.value.silenceClearSeconds
        if (clearSec <= 0) return
        val current = CaptureRepository.state.value.captionState
        if (!current.hasAnyCaptionText) return
        val elapsed = nowMs - current.lastCaptionUpdateMs
        if (current.lastCaptionUpdateMs > 0L && elapsed >= clearSec * 1000L) {
            CaptureRepository.updateCaptionState(
                current.copy(
                    committedTailText = "",
                    partialOpenText = "",
                    partialTailText = ""
                )
            )
        }
    }

    private fun destroySessionOnly() {
        val handle = sessionHandle
        sessionHandle = 0L
        activeSessionLang = null
        if (handle != 0L) {
            TinyAsrNative.destroyAsrSession(handle)
        }
    }

    private fun destroyModelsOnly() {
        val handle = modelsHandle
        modelsHandle = 0L
        loadedPackPath = null
        if (handle != 0L) {
            TinyAsrNative.destroyAsrModels(handle)
        }
    }

    companion object {
        private const val LIVE_PUSH_SAMPLES = 640 // 40 ms (1 tinyasr frame) for word-by-word live streaming
        private const val BACKFILL_STEP_SAMPLES = 6_400 // 400 ms per slice during startup catch-up
        private const val MAX_BACKFILL_SAMPLES = 96_000 // up to 6s catch-up on late model download
        private const val INITIAL_LOAD_ONLY_SKIP_SAMPLES = 24_000 // 1.5s threshold separating normal load from download delay
        private const val MAX_LIVE_QUEUE_CHUNKS = 80 // ~1.6s ceiling so captions never drift behind video
    }
}
