package com.agenticos.app.data.voice

import android.content.Context
import com.agenticos.app.data.sync.ActiveTurnForegroundService
import com.agenticos.app.domain.model.VoiceModelCatalog
import com.agenticos.app.domain.model.VoiceModelInstallState
import com.agenticos.app.domain.model.VoiceModelItem
import com.agenticos.app.domain.model.VoiceModelSpec
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class VoiceModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @Named("standard") private val httpClient: OkHttpClient,
) {
    private val modelsRoot: File
        get() = File(context.filesDir, "voice_models").apply { mkdirs() }

    private val _models = MutableStateFlow<List<VoiceModelItem>>(emptyList())
    val models: StateFlow<List<VoiceModelItem>> = _models.asStateFlow()

    private val activeDownloads = mutableMapOf<String, Job>()

    init {
        refreshCatalogState()
    }

    fun refreshCatalogState() {
        val currentMap = _models.value.associateBy { it.spec.id }
        _models.value = VoiceModelCatalog.models.map { spec ->
            val existing = currentMap[spec.id]
            if (existing?.installState == VoiceModelInstallState.DOWNLOADING) {
                existing
            } else {
                inspectDiskState(spec)
            }
        }
    }

    fun modelDir(modelId: String): File = File(modelsRoot, modelId)

    fun isInstalled(modelId: String): Boolean {
        val dir = modelDir(modelId)
        val marker = File(dir, ".installed_version")
        return dir.isDirectory && marker.isFile
    }

    suspend fun downloadOrUpdate(modelId: String) = coroutineScope {
        val spec = VoiceModelCatalog.byId(modelId) ?: return@coroutineScope
        if (activeDownloads[modelId]?.isActive == true) return@coroutineScope

        val job = launch(Dispatchers.IO) {
            ActiveTurnForegroundService.acquire(context, "Downloading ${spec.name}…")
            updateItem(modelId) {
                it.copy(installState = VoiceModelInstallState.DOWNLOADING, progress = 0.02f, errorMessage = null)
            }
            val targetDir = modelDir(modelId)
            val stagingDir = File(modelsRoot, "${modelId}.tmp").apply {
                deleteRecursively()
                mkdirs()
            }
            try {
                val archiveUrl = spec.archiveUrl
                if (!archiveUrl.isNullOrBlank()) {
                    val archiveFile = File(stagingDir, "bundle.tar.bz2")
                    downloadFile(archiveUrl, archiveFile) { frac ->
                        updateItem(modelId) { it.copy(progress = (frac * 0.78f).coerceIn(0.02f, 0.78f)) }
                    }
                    updateItem(modelId) { it.copy(progress = 0.82f) }
                    extractTarBz2(archiveFile, stagingDir)
                    archiveFile.delete()
                } else {
                    val files = spec.files
                    val totalExpected = files.sumOf { it.expectedBytes.coerceAtLeast(1L) }.toFloat()
                    var completedBytes = 0L
                    for (fileSpec in files) {
                        val dest = File(stagingDir, fileSpec.relativePath).apply { parentFile?.mkdirs() }
                        downloadFile(fileSpec.url, dest) { frac ->
                            val approx = completedBytes + (fileSpec.expectedBytes.coerceAtLeast(1L) * frac)
                            updateItem(modelId) {
                                it.copy(progress = (approx / totalExpected).coerceIn(0.02f, 0.96f))
                            }
                        }
                        completedBytes += dest.length()
                    }
                }
                File(stagingDir, ".installed_version").writeText(spec.version)
                targetDir.deleteRecursively()
                if (!stagingDir.renameTo(targetDir)) {
                    stagingDir.copyRecursively(targetDir, overwrite = true)
                    stagingDir.deleteRecursively()
                }
                val installedItem = inspectDiskState(spec)
                updateItem(modelId) { installedItem }
            } catch (ce: CancellationException) {
                stagingDir.deleteRecursively()
                updateItem(modelId) { inspectDiskState(spec) }
                throw ce
            } catch (err: Exception) {
                stagingDir.deleteRecursively()
                updateItem(modelId) {
                    it.copy(
                        installState = VoiceModelInstallState.ERROR,
                        progress = 0f,
                        errorMessage = err.message ?: "Download failed",
                    )
                }
            } finally {
                ActiveTurnForegroundService.release(context)
                activeDownloads.remove(modelId)
            }
        }
        activeDownloads[modelId] = job
        job.join()
    }

    fun cancelDownload(modelId: String) {
        activeDownloads.remove(modelId)?.cancel()
        VoiceModelCatalog.byId(modelId)?.let { spec ->
            updateItem(modelId) { inspectDiskState(spec) }
        }
    }

    suspend fun deleteModel(modelId: String) = withContext(Dispatchers.IO) {
        activeDownloads.remove(modelId)?.cancel()
        modelDir(modelId).deleteRecursively()
        File(modelsRoot, "${modelId}.tmp").deleteRecursively()
        VoiceModelCatalog.byId(modelId)?.let { spec ->
            updateItem(modelId) { inspectDiskState(spec) }
        }
    }

    private fun inspectDiskState(spec: VoiceModelSpec): VoiceModelItem {
        val dir = modelDir(spec.id)
        val marker = File(dir, ".installed_version")
        if (!dir.isDirectory || !marker.isFile) {
            return VoiceModelItem(spec = spec, installState = VoiceModelInstallState.NOT_INSTALLED)
        }
        val installedVersion = runCatching { marker.readText().trim() }.getOrDefault("")
        val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val state = if (installedVersion != spec.version) {
            VoiceModelInstallState.UPDATE_AVAILABLE
        } else {
            VoiceModelInstallState.INSTALLED
        }
        return VoiceModelItem(
            spec = spec,
            installState = state,
            progress = 1f,
            installedBytes = bytes,
        )
    }

    private fun updateItem(modelId: String, transform: (VoiceModelItem) -> VoiceModelItem) {
        _models.update { list ->
            list.map { if (it.spec.id == modelId) transform(it) else it }
        }
    }

    private fun downloadFile(url: String, dest: File, onProgress: (Float) -> Unit) {
        val req = Request.Builder().url(url).build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} downloading ${dest.name}")
            }
            val body = resp.body ?: throw IllegalStateException("Empty body for ${dest.name}")
            val total = body.contentLength()
            val buf = ByteArray(16 * 1024)
            var downloaded = 0L
            body.byteStream().use { input ->
                FileOutputStream(dest).use { out ->
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        out.write(buf, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }
    }

    private fun extractTarBz2(archiveFile: File, destDir: File) {
        val canonicalDest = destDir.canonicalFile
        BufferedInputStream(FileInputStream(archiveFile)).use { rawIn ->
            BZip2CompressorInputStream(rawIn).use { bzIn ->
                TarArchiveInputStream(bzIn).use { tarIn ->
                    var entry = tarIn.nextEntry
                    val buf = ByteArray(16 * 1024)
                    while (entry != null) {
                        // Strip top-level archive folder if present so files land cleanly inside destDir
                        val rawName = entry.name.trimStart('/')
                        val stripped = if ('/' in rawName) rawName.substringAfter('/') else rawName
                        if (stripped.isNotBlank()) {
                            val outFile = File(destDir, stripped).canonicalFile
                            if (!outFile.path.startsWith(canonicalDest.path + File.separator) && outFile != canonicalDest) {
                                throw SecurityException("Blocked tar path traversal: ${entry.name}")
                            }
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { out ->
                                    while (true) {
                                        val read = tarIn.read(buf)
                                        if (read < 0) break
                                        out.write(buf, 0, read)
                                    }
                                }
                            }
                        }
                        entry = tarIn.nextEntry
                    }
                }
            }
        }
    }
}
