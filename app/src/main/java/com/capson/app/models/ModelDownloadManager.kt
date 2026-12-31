package com.capson.app.models

import android.content.Context
import com.capson.app.diagnostics.DiagnosticLogRepository
import com.capson.app.nativebridge.TinyAsrNative
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

enum class DownloadStage {
    QUEUED,
    DOWNLOADING,
    DECOMPRESSING,
    VERIFYING,
    PAUSED,
    FAILED
}

data class ActiveDownloadState(
    val packFileName: String,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val stage: DownloadStage = DownloadStage.QUEUED,
    val errorMessage: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) {
            (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

data class InstalledPackInfo(
    val entry: TinyAsrPackEntry,
    val localTzfFile: File,
    val sizeBytesOnDisk: Long,
    val modelInternalLangs: List<String>
)

data class ModelManagerState(
    val installedPacks: Map<String, InstalledPackInfo> = emptyMap(),
    val downloads: Map<String, ActiveDownloadState> = emptyMap(),
    val coreModelsBytes: Long = 0L,
    val installedPacksBytes: Long = 0L,
    val partialCacheBytes: Long = 0L,
    val autoLanguageDetect: Boolean = true,
    val autoDownloadMissingModel: Boolean = true,
    val manualLanguageCode: String = "en",
    val lastError: String? = null
) {
    val totalStorageBytes: Long
        get() = coreModelsBytes + installedPacksBytes + partialCacheBytes

    val installedFileNames: Set<String>
        get() = installedPacks.keys
}

object ModelDownloadManager {
    private const val PREFS_NAME = "capson_model_prefs"
    private const val KEY_AUTO_DETECT = "auto_language_detect"
    private const val KEY_AUTO_DOWNLOAD = "auto_download_missing"
    private const val KEY_MANUAL_LANG = "manual_language_code"
    private const val META_SUFFIX = ".meta.json"
    private const val PART_SUFFIX = ".part"
    private const val HUGGINGFACE_BASE_URL =
        "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val userPausedPacks = ConcurrentHashMap.newKeySet<String>()
    private val recentlyDeletedPacks = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    var onPackDeleted: ((packFileName: String) -> Unit)? = null

    @Volatile
    private var initialized = false

    private val _state = MutableStateFlow(ModelManagerState())
    val state: StateFlow<ModelManagerState> = _state.asStateFlow()

    fun packsDirectory(context: Context): File =
        File(CoreModelAssets.modelsDirectory(context), "packs").apply { mkdirs() }

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _state.update {
                it.copy(
                    autoLanguageDetect = prefs.getBoolean(KEY_AUTO_DETECT, true),
                    autoDownloadMissingModel = prefs.getBoolean(KEY_AUTO_DOWNLOAD, true),
                    manualLanguageCode = prefs.getString(KEY_MANUAL_LANG, "en") ?: "en"
                )
            }
            refreshInstalledState(appCtx)
            initialized = true
        }
    }

    fun setAutoLanguageDetect(context: Context, enabled: Boolean) {
        ensureInitialized(context)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_DETECT, enabled)
            .apply()
        _state.update { it.copy(autoLanguageDetect = enabled) }
    }

    fun setAutoDownloadMissingModel(context: Context, enabled: Boolean) {
        ensureInitialized(context)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_DOWNLOAD, enabled)
            .apply()
        _state.update { it.copy(autoDownloadMissingModel = enabled) }
    }

    fun setManualLanguage(context: Context, languageCode: String) {
        ensureInitialized(context)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MANUAL_LANG, languageCode)
            .apply()
        _state.update { it.copy(manualLanguageCode = languageCode) }
    }

    fun refreshInstalledState(context: Context) {
        val coreDir = CoreModelAssets.modelsDirectory(context)
        val packsDir = packsDirectory(context)

        val coreBytes = listOf("silero_vad.onnx", "tinylid.bin", "tinypar.tpar")
            .sumOf { name -> File(coreDir, name).takeIf { it.exists() }?.length() ?: 0L }

        val installed = linkedMapOf<String, InstalledPackInfo>()
        var packsBytes = 0L
        var partialBytes = 0L

        val files = packsDir.listFiles().orEmpty()
        for (file in files) {
            if (file.name.endsWith(PART_SUFFIX)) {
                partialBytes += file.length()
            }
        }

        for (entry in MilestoneRegistry.allPacks) {
            val tzfFile = File(packsDir, entry.tzfFileName)
            if (tzfFile.exists() && tzfFile.length() > 0L) {
                val size = tzfFile.length()
                packsBytes += size
                val metaLangs = readMetaLangs(File(packsDir, "${entry.packId}$META_SUFFIX"))
                    ?: entry.languageCodes
                installed[entry.fileName] = InstalledPackInfo(
                    entry = entry,
                    localTzfFile = tzfFile,
                    sizeBytesOnDisk = size,
                    modelInternalLangs = metaLangs
                )
            }
        }

        // Surface existing partial downloads so the user can resume or delete them cleanly.
        val existingPartDownloads = _state.value.downloads.toMutableMap()
        for (entry in MilestoneRegistry.allPacks) {
            if (!installed.containsKey(entry.fileName) && !existingPartDownloads.containsKey(entry.fileName)) {
                val partFile = File(packsDir, "${entry.fileName}$PART_SUFFIX")
                if (partFile.exists() && partFile.length() > 0L) {
                    existingPartDownloads[entry.fileName] = ActiveDownloadState(
                        packFileName = entry.fileName,
                        bytesDownloaded = partFile.length(),
                        totalBytes = (entry.sizeMiB * 1024.0 * 1024.0).toLong(),
                        stage = DownloadStage.PAUSED
                    )
                }
            }
        }

        _state.update {
            it.copy(
                installedPacks = installed,
                downloads = existingPartDownloads,
                coreModelsBytes = coreBytes,
                installedPacksBytes = packsBytes,
                partialCacheBytes = partialBytes
            )
        }
    }

    fun isPausedByUser(fileName: String): Boolean = userPausedPacks.contains(fileName)

    fun isRecentlyDeletedByUser(fileName: String): Boolean = recentlyDeletedPacks.contains(fileName)

    fun clearDeletedMarks() {
        recentlyDeletedPacks.clear()
    }

    fun startDownload(context: Context, pack: TinyAsrPackEntry) {
        val appCtx = context.applicationContext
        ensureInitialized(appCtx)
        userPausedPacks.remove(pack.fileName)
        recentlyDeletedPacks.remove(pack.fileName)
        if (_state.value.installedPacks.containsKey(pack.fileName)) {
            return
        }

        val jobToStart: Job? = synchronized(activeJobs) {
            val existingJob = activeJobs[pack.fileName]
            if (existingJob != null && existingJob.isActive) {
                return
            }

            val existingPartLen = File(packsDirectory(appCtx), "${pack.fileName}$PART_SUFFIX")
                .takeIf { it.exists() }?.length() ?: 0L
            val estimatedTotal = (pack.sizeMiB * 1024.0 * 1024.0).toLong()
            updateDownloadState(
                pack.fileName,
                ActiveDownloadState(
                    packFileName = pack.fileName,
                    bytesDownloaded = existingPartLen,
                    totalBytes = estimatedTotal,
                    stage = DownloadStage.QUEUED
                )
            )

            val job = scope.launch(start = CoroutineStart.LAZY) {
                runCatching {
                    downloadAndInstallPack(appCtx, pack)
                }.onFailure { err ->
                    if (err is CancellationException) {
                        val partLen = File(packsDirectory(appCtx), "${pack.fileName}$PART_SUFFIX")
                            .takeIf { it.exists() }?.length() ?: 0L
                        updateDownloadState(
                            pack.fileName,
                            ActiveDownloadState(
                                packFileName = pack.fileName,
                                bytesDownloaded = partLen,
                                totalBytes = estimatedTotal,
                                stage = DownloadStage.PAUSED
                            )
                        )
                    } else {
                        val partLen = File(packsDirectory(appCtx), "${pack.fileName}$PART_SUFFIX")
                            .takeIf { it.exists() }?.length() ?: 0L
                        DiagnosticLogRepository.log(
                            "Models",
                            "Download failed (${pack.fileName}): ${err.message ?: err.javaClass.simpleName}",
                            isError = true
                        )
                        updateDownloadState(
                            pack.fileName,
                            ActiveDownloadState(
                                packFileName = pack.fileName,
                                bytesDownloaded = partLen,
                                totalBytes = estimatedTotal,
                                stage = DownloadStage.FAILED,
                                errorMessage = err.message ?: err.javaClass.simpleName
                            )
                        )
                    }
                    refreshInstalledState(appCtx)
                }
            }
            activeJobs[pack.fileName] = job
            job.invokeOnCompletion {
                activeJobs.remove(pack.fileName, job)
            }
            job
        }
        jobToStart?.start()
    }

    fun pauseOrCancelDownload(context: Context, fileName: String) {
        userPausedPacks.add(fileName)
        activeJobs[fileName]?.cancel()
        activeJobs.remove(fileName)
        val appCtx = context.applicationContext
        val existing = _state.value.downloads[fileName]
        val partLen = File(packsDirectory(appCtx), "$fileName$PART_SUFFIX")
            .takeIf { it.exists() }?.length() ?: existing?.bytesDownloaded ?: 0L
        val total = existing?.totalBytes ?: MilestoneRegistry.allPacks
            .firstOrNull { it.fileName == fileName }
            ?.let { (it.sizeMiB * 1024.0 * 1024.0).toLong() } ?: 0L
        if (partLen > 0L || existing != null) {
            updateDownloadState(
                fileName,
                ActiveDownloadState(
                    packFileName = fileName,
                    bytesDownloaded = partLen,
                    totalBytes = total,
                    stage = DownloadStage.PAUSED
                )
            )
        }
        refreshInstalledState(appCtx)
    }

    fun deletePackOrPartial(context: Context, pack: TinyAsrPackEntry) {
        val appCtx = context.applicationContext
        userPausedPacks.remove(pack.fileName)
        recentlyDeletedPacks.add(pack.fileName)
        activeJobs[pack.fileName]?.cancel()
        activeJobs.remove(pack.fileName)

        val packsDir = packsDirectory(appCtx)
        File(packsDir, pack.tzfFileName).delete()
        File(packsDir, "${pack.packId}$META_SUFFIX").delete()
        File(packsDir, "${pack.fileName}$PART_SUFFIX").delete()
        File(packsDir, "${pack.tzfFileName}.tmp").delete()

        _state.update { current ->
            val updatedDownloads = current.downloads.toMutableMap()
            updatedDownloads.remove(pack.fileName)
            current.copy(downloads = updatedDownloads, lastError = null)
        }
        refreshInstalledState(appCtx)
        onPackDeleted?.invoke(pack.fileName)
    }

    fun getInstalledPack(fileName: String): InstalledPackInfo? =
        _state.value.installedPacks[fileName]

    private suspend fun downloadAndInstallPack(context: Context, pack: TinyAsrPackEntry) {
        val packsDir = packsDirectory(context)
        val partFile = File(packsDir, "${pack.fileName}$PART_SUFFIX")
        val tmpTzfFile = File(packsDir, "${pack.tzfFileName}.tmp")
        val finalTzfFile = File(packsDir, pack.tzfFileName)
        val metaFile = File(packsDir, "${pack.packId}$META_SUFFIX")

        val estimatedTotal = (pack.sizeMiB * 1024.0 * 1024.0).toLong()
        updateDownloadState(
            pack.fileName,
            ActiveDownloadState(
                packFileName = pack.fileName,
                bytesDownloaded = partFile.takeIf { it.exists() }?.length() ?: 0L,
                totalBytes = estimatedTotal,
                stage = DownloadStage.DOWNLOADING
            )
        )

        var attempts = 0
        var downloadedOk = false
        var lastError: Throwable? = null

        while (attempts < 3 && !downloadedOk) {
            attempts++
            try {
                runInterruptible {
                    downloadWithResume(pack, partFile, estimatedTotal)
                }
                downloadedOk = true
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
            }
        }

        if (!downloadedOk) {
            throw lastError ?: IllegalStateException("Download failed for ${pack.fileName}")
        }

        updateDownloadState(
            pack.fileName,
            ActiveDownloadState(
                packFileName = pack.fileName,
                bytesDownloaded = partFile.length(),
                totalBytes = partFile.length(),
                stage = DownloadStage.DECOMPRESSING
            )
        )

        try {
            partFile.inputStream().buffered(32 * 1024).use { rawIn ->
                GZIPInputStream(rawIn).use { gzIn ->
                    FileOutputStream(tmpTzfFile).buffered(64 * 1024).use { out ->
                        gzIn.copyTo(out, bufferSize = 32 * 1024)
                    }
                }
            }
        } catch (t: Throwable) {
            tmpTzfFile.delete()
            partFile.delete()
            throw IllegalStateException("Corrupt gzip stream in ${pack.fileName}: ${t.message}", t)
        }

        updateDownloadState(
            pack.fileName,
            ActiveDownloadState(
                packFileName = pack.fileName,
                bytesDownloaded = partFile.length(),
                totalBytes = partFile.length(),
                stage = DownloadStage.VERIFYING
            )
        )

        val corePaths = CoreModelAssets.ensureExtracted(context)
        val inspection = TinyAsrNative.inspectAsrPack(
            tzfPath = tmpTzfFile.absolutePath,
            vadPath = corePaths.vadFile.absolutePath
        )
        if (!inspection.ok) {
            tmpTzfFile.delete()
            partFile.delete()
            throw IllegalStateException(inspection.errorMessage ?: "Downloaded model verification failed")
        }

        if (finalTzfFile.exists()) {
            finalTzfFile.delete()
        }
        check(tmpTzfFile.renameTo(finalTzfFile)) {
            "Failed to finalize model file ${pack.tzfFileName}"
        }
        writeMetaLangs(metaFile, inspection.langs.ifEmpty { pack.languageCodes })
        partFile.delete()
        DiagnosticLogRepository.log("Models", "Installed ${pack.tzfFileName} (${inspection.langs.joinToString()})")

        _state.update { current ->
            val updated = current.downloads.toMutableMap()
            updated.remove(pack.fileName)
            current.copy(downloads = updated, lastError = null)
        }
        refreshInstalledState(context)
    }

    private fun downloadWithResume(
        pack: TinyAsrPackEntry,
        partFile: File,
        estimatedTotalBytes: Long
    ) {
        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        val targetUrl = "$HUGGINGFACE_BASE_URL${pack.fileName}"
        val connection = openFollowingRedirects(targetUrl, existingBytes)

        try {
            val code = connection.responseCode
            if (code == 416 && existingBytes > 0L) {
                // Range outside file size: either completed already or stale partial file.
                connection.disconnect()
                val freshConn = openFollowingRedirects(targetUrl, 0L)
                try {
                    streamBodyToFile(freshConn, pack.fileName, partFile, append = false, resumeOffset = 0L, estimatedTotalBytes)
                } finally {
                    freshConn.disconnect()
                }
                return
            }

            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code while downloading ${pack.fileName}")
            }

            val isPartial = code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L
            val resumeOffset = if (isPartial) existingBytes else 0L
            streamBodyToFile(
                connection = connection,
                packFileName = pack.fileName,
                partFile = partFile,
                append = isPartial,
                resumeOffset = resumeOffset,
                estimatedTotalBytes = estimatedTotalBytes
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun streamBodyToFile(
        connection: HttpURLConnection,
        packFileName: String,
        partFile: File,
        append: Boolean,
        resumeOffset: Long,
        estimatedTotalBytes: Long
    ) {
        val contentLen = connection.contentLengthLong
        val totalBytes = when {
            append && contentLen > 0L -> resumeOffset + contentLen
            contentLen > 0L -> contentLen
            else -> estimatedTotalBytes
        }

        var written = resumeOffset
        var lastReportMs = 0L
        val buf = ByteArray(32 * 1024)

        val input: InputStream = connection.inputStream
        input.use { stream ->
            FileOutputStream(partFile, append).use { out ->
                while (true) {
                    if (Thread.currentThread().isInterrupted) {
                        throw CancellationException("Download cancelled")
                    }
                    val read = stream.read(buf)
                    if (read == -1) break
                    out.write(buf, 0, read)
                    written += read
                    val now = System.currentTimeMillis()
                    if (now - lastReportMs >= 150L) {
                        lastReportMs = now
                        updateDownloadState(
                            packFileName,
                            ActiveDownloadState(
                                packFileName = packFileName,
                                bytesDownloaded = written,
                                totalBytes = totalBytes,
                                stage = DownloadStage.DOWNLOADING
                            )
                        )
                    }
                }
                out.flush()
            }
        }
    }

    private fun openFollowingRedirects(urlStr: String, rangeStartBytes: Long): HttpURLConnection {
        var currentUrl = urlStr
        for (hop in 0 until 8) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "CapsOn-Android/0.4")
                if (rangeStartBytes > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStartBytes-")
                }
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val nextLocation = conn.getHeaderField("Location")
                conn.disconnect()
                if (nextLocation.isNullOrBlank()) {
                    throw IllegalStateException("Redirect without Location header ($code)")
                }
                currentUrl = URL(URL(currentUrl), nextLocation).toString()
                continue
            }
            return conn
        }
        throw IllegalStateException("Too many redirects downloading $urlStr")
    }

    private fun updateDownloadState(fileName: String, state: ActiveDownloadState) {
        _state.update { current ->
            val updated = current.downloads.toMutableMap()
            updated[fileName] = state
            current.copy(downloads = updated)
        }
    }

    private fun writeMetaLangs(file: File, langs: List<String>) {
        runCatching {
            val json = JSONObject().put("langs", JSONArray(langs))
            file.writeText(json.toString())
        }
    }

    private fun readMetaLangs(file: File): List<String>? {
        if (!file.exists()) return null
        return runCatching {
            val obj = JSONObject(file.readText())
            val arr = obj.optJSONArray("langs") ?: return null
            buildList {
                for (i in 0 until arr.length()) {
                    add(arr.getString(i))
                }
            }.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }
}
