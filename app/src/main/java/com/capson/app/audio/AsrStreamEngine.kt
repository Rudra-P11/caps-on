package com.capson.app.audio

import android.content.Context
import android.os.Process
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.history.TranscriptRepository
import com.capson.app.models.CoreModelAssets
import com.capson.app.models.MilestoneRegistry
import com.capson.app.models.ModelDownloadManager
import com.capson.app.nativebridge.AsrModelsLoadResult
import com.capson.app.nativebridge.AsrStreamEvent
import com.capson.app.nativebridge.AsrWord
import com.capson.app.nativebridge.TinyAsrNative
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Pre-loads the target TinyASR model in the background while the user responds to Android's
 * MediaProjection consent prompt, cutting startup caption latency down near 0 ms after confirmation.
 */
object PrewarmedModelsCache {
    private data class CachedHandle(
        val packPath: String,
        val threads: Int,
        val paraEnabled: Boolean,
        val handle: Long
    )

    private val lock = Any()
    private var cached: CachedHandle? = null

    @Volatile
    private var loading = false

    fun prewarmIfNeeded(context: Context) {
        val appCtx = context.applicationContext
        AsrPreferencesRepository.ensureLoaded(appCtx)
        ModelDownloadManager.ensureInitialized(appCtx)
        val modelState = ModelDownloadManager.state.value
        val targetLang = if (modelState.autoLanguageDetect) "en" else modelState.manualLanguageCode
        val resolved = MilestoneRegistry.resolvePackForLanguage(targetLang, modelState.installedFileNames)
            ?.takeIf { it.isAlreadyInstalled } ?: return
        val tzfFile = modelState.installedPacks[resolved.pack.fileName]?.localTzfFile ?: return
        val prefs = AsrPreferencesRepository.settings.value

        synchronized(lock) {
            if (loading) return
            val existing = cached
            if (existing != null &&
                existing.packPath == tzfFile.absolutePath &&
                existing.threads == prefs.cpuThreads &&
                existing.paraEnabled == prefs.useParagraphFormatting
            ) {
                return
            }
            loading = true
        }

        thread(start = true, name = "CapsOn-Prewarm") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            try {
                val corePaths = CoreModelAssets.ensureExtracted(appCtx)
                val paraPath = if (prefs.useParagraphFormatting) corePaths.paraFile.absolutePath else ""
                val loadRes = TinyAsrNative.loadAsrModels(
                    tzfPath = tzfFile.absolutePath,
                    vadPath = corePaths.vadFile.absolutePath,
                    paraPath = paraPath,
                    threads = prefs.cpuThreads
                )
                if (loadRes.ok && loadRes.handle != 0L) {
                    val staleHandle: Long?
                    synchronized(lock) {
                        staleHandle = cached?.handle
                        cached = CachedHandle(
                            packPath = tzfFile.absolutePath,
                            threads = prefs.cpuThreads,
                            paraEnabled = prefs.useParagraphFormatting,
                            handle = loadRes.handle
                        )
                    }
                    if (staleHandle != null && staleHandle != 0L) {
                        TinyAsrNative.destroyAsrModels(staleHandle)
                    }
                    DiagnosticLogRepository.log("ASR", "Pre-warmed ${tzfFile.name} (${loadRes.elapsedMs} ms)")
                }
            } finally {
                loading = false
            }
        }
    }

    fun takeOrLoad(
        context: Context,
        tzfPath: String,
        vadPath: String,
        paraPath: String,
        threads: Int
    ): AsrModelsLoadResult {
        val paraEnabled = paraPath.isNotBlank()
        synchronized(lock) {
            val hit = cached
            if (hit != null &&
                hit.packPath == tzfPath &&
                hit.threads == threads &&
                hit.paraEnabled == paraEnabled
            ) {
                cached = null
                return AsrModelsLoadResult(
                    ok = true,
                    handle = hit.handle,
                    paraLoaded = paraEnabled,
                    elapsedMs = 0L
                )
            }
        }
        return TinyAsrNative.loadAsrModels(
            tzfPath = tzfPath,
            vadPath = vadPath,
            paraPath = paraPath,
            threads = threads
        )
    }

    fun clear() {
        val toFree: Long?
        synchronized(lock) {
            toFree = cached?.handle
            cached = null
        }
        if (toFree != null && toFree != 0L) {
            TinyAsrNative.destroyAsrModels(toFree)
        }
    }
}

/**
 * Dedicated background streaming ASR worker.
 * Handles model loading, startup audio backfill without frame gaps, live streaming chunks,
 * mid-session language switching, monotonic session timestamps, and transcript persistence.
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
        data object SaveNow : Command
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

    private var transcriptSessionId = TranscriptRepository.newSessionId()
    private var transcriptCreatedAtMs = System.currentTimeMillis()
    private var timelineOffsetSec = 0f
    private var subSessionWordStartIndex = 0

    private val committedWords = ArrayList<AsrWord>()
    private val fullTranscriptBuilder = StringBuilder()
    private val wordPacer = WordRevealPacer()
    private val pacerExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "CapsOn-WordPacer").apply { isDaemon = true }
    }
    @Volatile
    private var pendingPacerTask: ScheduledFuture<*>? = null
    private var partialEventCount = 0
    private var commitEventCount = 0
    private var smoothedRtf = 0f

    @Synchronized
    fun start() {
        if (running) return
        AsrPreferencesRepository.ensureLoaded(context)
        TranscriptRepository.ensureLoaded(context)
        transcriptSessionId = TranscriptRepository.newSessionId()
        transcriptCreatedAtMs = System.currentTimeMillis()
        timelineOffsetSec = 0f
        subSessionWordStartIndex = 0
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
            liveAudioQueue.poll()
            liveAudioQueue.offer(samples16k)
        }
    }

    fun pauseAndFlush() {
        acceptLiveAudio = false
        liveAudioQueue.clear()
        commandQueue.offer(Command.PauseAndFlush)
    }

    fun saveTranscriptSnapshotNow() {
        if (running) {
            commandQueue.offer(Command.SaveNow)
        }
    }

    @Synchronized
    fun stopAndDestroy() {
        acceptLiveAudio = false
        liveAudioQueue.clear()
        cancelPacerTick()
        wordPacer.clear()
        if (running) {
            running = false
            commandQueue.offer(Command.StopAndDestroy)
            workerThread?.let { t -> runCatching { t.join(1_500L) } }
            workerThread = null
        }
        runCatching { pacerExecutor.shutdownNow() }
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
                            flushPendingAndFinishSession(pcmChunkAccumulator)
                            destroyModelsOnly()
                            cancelPacerTick()
                            wordPacer.clear()
                            committedWords.clear()
                            fullTranscriptBuilder.clear()
                            subSessionWordStartIndex = 0
                            timelineOffsetSec = 0f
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
                    Command.SaveNow -> {
                        persistTranscript(force = true)
                        continue
                    }
                    Command.StopAndDestroy -> {
                        flushPendingAndFinishSession(pcmChunkAccumulator)
                        break
                    }
                    null -> {}
                }

                if (sessionHandle != 0L) {
                    while (liveAudioQueue.size > MAX_LIVE_QUEUE_CHUNKS) {
                        liveAudioQueue.poll()
                    }
                    val audio = liveAudioQueue.poll(30L, TimeUnit.MILLISECONDS)
                    if (audio != null) {
                        // Push uniform small chunks unless backed up, avoiding 12-chunk batch bursts.
                        val maxDrain = if (liveAudioQueue.size > 14) 6 else 1
                        val drained = ArrayList<FloatArray>(maxDrain + 1)
                        drained.add(audio)
                        liveAudioQueue.drainTo(drained, maxDrain)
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
                    when (cmd) {
                        is Command.Activate -> {
                            pcmChunkAccumulator.clear()
                            handleActivate(cmd.spec)
                        }
                        Command.SaveNow -> persistTranscript(force = true)
                        Command.StopAndDestroy -> break
                        else -> {}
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

        // Close any previous open session first so committed words flush with timestamps cleanly.
        if (sessionHandle != 0L) {
            val finishRes = TinyAsrNative.finishAsrSession(sessionHandle)
            if (finishRes.ok) {
                applyEvents(finishRes.events, fromFinish = true)
            }
            destroySessionOnly()
        }

        if (committedWords.isNotEmpty()) {
            timelineOffsetSec = (committedWords.last().endSec + 0.25f).coerceAtLeast(timelineOffsetSec)
        }
        subSessionWordStartIndex = committedWords.size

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
            val loadRes = PrewarmedModelsCache.takeOrLoad(
                context = context,
                tzfPath = spec.tzfFile.absolutePath,
                vadPath = corePaths.vadFile.absolutePath,
                paraPath = paraPath,
                threads = prefs.cpuThreads
            )
            if (!loadRes.ok || loadRes.handle == 0L) {
                val msg = loadRes.errorMessage ?: "Failed to load ASR model"
                DiagnosticLogRepository.log("ASR", "Model load failed (${spec.tzfFile.name}): $msg", isError = true)
                CaptureRepository.updateCaptionState(
                    CaptureRepository.state.value.captionState.copy(
                        isEngineLoadingModel = false,
                        asrError = msg
                    )
                )
                return
            }
            modelsHandle = loadRes.handle
            loadedPackPath = spec.tzfFile.absolutePath
            DiagnosticLogRepository.log(
                "ASR",
                "Loaded ${spec.tzfFile.name} (${loadRes.elapsedMs} ms, threads=${prefs.cpuThreads}, tinypar=${loadRes.paraLoaded})"
            )
        }

        val sessionRes = TinyAsrNative.createAsrSession(
            modelsHandle = modelsHandle,
            lang = spec.languageCode,
            beam = prefs.beamWidth,
            lowCpu = prefs.lowCpuMode
        )
        if (!sessionRes.ok || sessionRes.handle == 0L) {
            val msg = sessionRes.errorMessage ?: "Failed to create ASR session"
            DiagnosticLogRepository.log("ASR", "Session init failed (${spec.languageCode}): $msg", isError = true)
            CaptureRepository.updateCaptionState(
                CaptureRepository.state.value.captionState.copy(
                    isEngineLoadingModel = false,
                    asrError = msg
                )
            )
            return
        }

        sessionHandle = sessionRes.handle
        activeSessionLang = sessionRes.resolvedLang
        DiagnosticLogRepository.log(
            "ASR",
            "Started streaming session (lang=${sessionRes.resolvedLang}, beam=${prefs.beamWidth}, lowCpu=${prefs.lowCpuMode})"
        )

        liveAudioQueue.clear()
        val rawSnapshot: FloatArray = synchronized(CaptureRepository.ringBuffer16k) {
            acceptLiveAudio = true
            if (needsInitialBackfill) CaptureRepository.ringBuffer16k.snapshot() else FloatArray(0)
        }
        val bufferedSnapshot: FloatArray = when {
            rawSnapshot.size > MAX_BACKFILL_SAMPLES ->
                rawSnapshot.copyOfRange(rawSnapshot.size - MAX_BACKFILL_SAMPLES, rawSnapshot.size)
            rawSnapshot.size in (LIVE_PUSH_SAMPLES until INITIAL_LOAD_ONLY_SKIP_SAMPLES) ->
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
            DiagnosticLogRepository.log("ASR", "Push error: ${res.errorMessage}", isError = true)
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
            if (committedWords.isNotEmpty()) {
                timelineOffsetSec = (committedWords.last().endSec + 0.25f).coerceAtLeast(timelineOffsetSec)
                subSessionWordStartIndex = committedWords.size
            }
            persistTranscript(force = false)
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
                        committedWords.addAll(offsetWords(ev.words))
                        rebuildFullTranscript()
                        commitEventCount++
                        committedChanged = true
                        sawUpdate = true
                    }
                }
                is AsrStreamEvent.Replace -> {
                    // Replace applies only to the current sub-session's committed words (preserving paused earlier segments).
                    while (committedWords.size > subSessionWordStartIndex) {
                        committedWords.removeAt(committedWords.lastIndex)
                    }
                    committedWords.addAll(offsetWords(ev.words))
                    rebuildFullTranscript()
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

        val asrSettings = AsrPreferencesRepository.settings.value
        val showProvisional = asrSettings.showProvisionalCaptions
        val fullText = fullTranscriptBuilder.toString().trim()
        val committedTail = CaptionWordFormatter.tailWindow(fullText, maxChars = 220)
        val rawOpen = if (showProvisional) partialOpenText else ""
        val rawTail = if (showProvisional) partialTailText else ""

        cancelPacerTick()
        val rendered = wordPacer.submit(
            committedTail = committedTail,
            partialOpen = rawOpen,
            partialTail = rawTail,
            immediate = fromFinish || !asrSettings.smoothWordPacing
        )

        CaptureRepository.updateCaptionState(
            CaptureRepository.state.value.captionState.copy(
                committedTailText = rendered.committedTailText,
                partialOpenText = rendered.partialOpenText,
                partialTailText = rendered.partialTailText,
                fullTranscriptText = fullText,
                committedWordCount = committedWords.size,
                partialEventCount = partialEventCount,
                commitEventCount = commitEventCount,
                lastPushRtf = smoothedRtf,
                lastCaptionUpdateMs = System.currentTimeMillis(),
                asrError = null
            )
        )

        if (!fromFinish && asrSettings.smoothWordPacing && wordPacer.hasPendingWords()) {
            schedulePacerStep(wordPacer.recommendedNextDelayMs())
        }

        if (committedChanged) {
            persistTranscript(force = false)
        }
    }

    private fun cancelPacerTick() {
        pendingPacerTask?.cancel(false)
        pendingPacerTask = null
    }

    private fun schedulePacerStep(delayMs: Long) {
        if (!running || pacerExecutor.isShutdown) return
        pendingPacerTask = runCatching {
            pacerExecutor.schedule({
                if (!running) return@schedule
                val (rendered, nextDelayMs) = wordPacer.step()
                CaptureRepository.updateCaptionState(
                    CaptureRepository.state.value.captionState.copy(
                        committedTailText = rendered.committedTailText,
                        partialOpenText = rendered.partialOpenText,
                        partialTailText = rendered.partialTailText,
                        lastCaptionUpdateMs = System.currentTimeMillis()
                    )
                )
                if (nextDelayMs != null && running) {
                    schedulePacerStep(nextDelayMs)
                }
            }, delayMs, TimeUnit.MILLISECONDS)
        }.getOrNull()
    }

    private fun offsetWords(words: List<AsrWord>): List<AsrWord> {
        if (timelineOffsetSec <= 0f) return words
        return words.map { w ->
            w.copy(
                startSec = w.startSec + timelineOffsetSec,
                endSec = w.endSec + timelineOffsetSec
            )
        }
    }

    private fun rebuildFullTranscript() {
        fullTranscriptBuilder.clear()
        CaptionWordFormatter.appendWords(fullTranscriptBuilder, committedWords)
    }

    private fun persistTranscript(force: Boolean) {
        val text = fullTranscriptBuilder.toString().trim()
        if (text.isEmpty() || committedWords.isEmpty()) return
        val capture = CaptureRepository.state.value
        val sourceLabel = if (capture.activeSourceMode == CaptureSourceMode.MICROPHONE_FALLBACK) {
            "Microphone fallback"
        } else {
            "Internal playback"
        }
        val lang = activeSessionLang
            ?: capture.captionState.activeAsrLanguage
            ?: capture.languageState.languageCode
            ?: "en"

        TranscriptRepository.saveOrUpdateSessionAsync(
            context = context,
            id = transcriptSessionId,
            createdAtMs = transcriptCreatedAtMs,
            languageCode = lang,
            sourceMode = sourceLabel,
            fullText = text,
            words = committedWords,
            forceEvenIfDisabled = force
        )
    }

    private fun maybeExpireStaleOverlayCaption(nowMs: Long) {
        val clearSec = AsrPreferencesRepository.settings.value.silenceClearSeconds
        if (clearSec <= 0) return
        val current = CaptureRepository.state.value.captionState
        if (!current.hasAnyCaptionText) return
        val elapsed = nowMs - current.lastCaptionUpdateMs
        if (current.lastCaptionUpdateMs > 0L && elapsed >= clearSec * 1000L) {
            cancelPacerTick()
            wordPacer.clear()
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
        private const val MAX_LIVE_QUEUE_CHUNKS = 60 // ~1.2s ceiling so captions never drift behind video
    }
}
