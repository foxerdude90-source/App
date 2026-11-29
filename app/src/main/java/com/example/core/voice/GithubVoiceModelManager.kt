package com.example.core.voice

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ResolvedOnnxModelFiles(
    val packId: String,
    val backend: VoiceEngineBackend,
    val modelPath: String,
    val tokensPath: String,
    val dataDirPath: String,
    val voicesPath: String = "",
    val lexiconPath: String = "",
)

/**
 * Downloads, extracts (.tar.bz2 via Apache Commons Compress), verifies, and manages
 * real open-source Kokoro-82M & Piper VITS neural ONNX models from GitHub Releases
 * inside app-private storage (`filesDir/voice_models/<packId>/`).
 */
object GithubVoiceModelManager {

    private val downloadClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun getModelsRootDir(context: Context): File =
        File(context.filesDir, "voice_models").apply { mkdirs() }

    fun getPackDir(context: Context, packId: String): File =
        File(getModelsRootDir(context), packId)

    /**
     * Scans the extracted model pack directory and verifies that all required ONNX neural
     * model files exist (`*.onnx`, `tokens.txt`, `espeak-ng-data`, and `voices.bin` for Kokoro).
     */
    fun resolveInstalledModel(context: Context, packId: String): ResolvedOnnxModelFiles? {
        val pack = GithubVoiceModelCatalog.byId(packId) ?: return null
        val root = getPackDir(context, packId)
        if (!root.exists() || !root.isDirectory) return null

        val allFiles = root.walkTopDown().toList()
        val onnxFiles = allFiles.filter { it.isFile && it.name.endsWith(".onnx", ignoreCase = true) && it.length() > 1_000_000L }
        val modelFile = onnxFiles.firstOrNull { it.name.equals("model.onnx", ignoreCase = true) }
            ?: onnxFiles.firstOrNull { it.name.equals("model.int8.onnx", ignoreCase = true) }
            ?: onnxFiles.maxByOrNull { it.length() }
            ?: return null

        val tokensFile = allFiles.firstOrNull { it.isFile && it.name.equals("tokens.txt", ignoreCase = true) }
            ?: return null

        val espeakDir = allFiles.firstOrNull { it.isDirectory && it.name.equals("espeak-ng-data", ignoreCase = true) }
        val dataDirPath = espeakDir?.absolutePath ?: ""

        val voicesFile = allFiles.firstOrNull { it.isFile && it.name.equals("voices.bin", ignoreCase = true) }
        if (pack.backend == VoiceEngineBackend.KOKORO_LOCAL && voicesFile == null) {
            return null
        }

        val lexiconFiles = allFiles
            .filter { it.isFile && it.name.startsWith("lexicon", ignoreCase = true) && it.name.endsWith(".txt", ignoreCase = true) }
            .sortedBy { it.name }
            .joinToString(",") { it.absolutePath }

        return ResolvedOnnxModelFiles(
            packId = packId,
            backend = pack.backend,
            modelPath = modelFile.absolutePath,
            tokensPath = tokensFile.absolutePath,
            dataDirPath = dataDirPath,
            voicesPath = voicesFile?.absolutePath ?: "",
            lexiconPath = lexiconFiles,
        )
    }

    /**
     * For Kokoro voices, automatically prefers full FP32 weights if the user installed them,
     * falling back to INT8 Kokoro if installed.
     */
    fun resolveBestInstalledPackForVoice(context: Context, profile: VoiceProfile): ResolvedOnnxModelFiles? {
        if (profile.engine == VoiceEngineBackend.KOKORO_LOCAL) {
            resolveInstalledModel(context, GithubVoiceModelCatalog.KOKORO_FP32_PACK_ID)?.let { return it }
            resolveInstalledModel(context, GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID)?.let { return it }
            return null
        }
        val packId = profile.modelPackId ?: return null
        return resolveInstalledModel(context, packId)
    }

    fun isPackInstalled(context: Context, packId: String): Boolean =
        resolveInstalledModel(context, packId) != null

    fun getPackDiskSizeBytes(context: Context, packId: String): Long {
        val dir = getPackDir(context, packId)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun getAllPackStatuses(context: Context): List<ModelPackStatus> =
        GithubVoiceModelCatalog.packs.map { pack ->
            val installed = isPackInstalled(context, pack.id)
            ModelPackStatus(
                pack = pack,
                isInstalled = installed,
                installedSizeBytes = if (installed) getPackDiskSizeBytes(context, pack.id) else 0L,
            )
        }

    fun deletePack(context: Context, packId: String): Boolean {
        val dir = getPackDir(context, packId)
        return if (dir.exists()) dir.deleteRecursively() else true
    }

    /**
     * Streams a real `.tar.bz2` archive from GitHub Releases and extracts it atomically into
     * `filesDir/voice_models/<packId>/` with Zip-Slip path validation.
     */
    suspend fun downloadAndInstallPack(
        context: Context,
        pack: GithubVoiceModelPack,
        onProgress: (progress: Float, statusText: String) -> Unit,
    ): ResolvedOnnxModelFiles = withContext(Dispatchers.IO) {
        val stagingArchive = File(context.cacheDir, "${pack.id}_${System.currentTimeMillis()}.tar.bz2")
        val stagingDir = File(getModelsRootDir(context), "${pack.id}_staging_${System.currentTimeMillis()}")
        val finalDir = getPackDir(context, pack.id)

        try {
            onProgress(0.02f, "Connecting to GitHub Releases (${pack.repoName})...")
            val request = Request.Builder()
                .url(pack.downloadUrl)
                .header("User-Agent", "Clipper-Android/1.0")
                .build()

            downloadClient.newCall(request).execute().use { response ->
                require(response.isSuccessful) {
                    "GitHub download failed (HTTP ${response.code}) for ${pack.title}."
                }
                val body = response.body ?: error("Empty download response from GitHub.")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: (pack.estimatedSizeMb * 1024L * 1024L)

                body.byteStream().use { input ->
                    FileOutputStream(stagingArchive).use { output ->
                        val buffer = ByteArray(65536)
                        var downloaded = 0L
                        var lastReport = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReport >= 160L) {
                                lastReport = now
                                val dlFrac = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                val dlMb = downloaded / (1024f * 1024f)
                                val totMb = totalBytes / (1024f * 1024f)
                                onProgress(
                                    0.03f + dlFrac * 0.67f,
                                    String.format(java.util.Locale.US, "Downloading %.1f / %.0f MB...", dlMb, totMb),
                                )
                            }
                        }
                        output.flush()
                    }
                }
            }

            currentCoroutineContext().ensureActive()
            onProgress(0.74f, "Extracting neural ONNX weights (.tar.bz2)...")
            extractTarBz2Archive(stagingArchive, stagingDir) { extractedCount ->
                val frac = (extractedCount / 180f).coerceIn(0f, 1f)
                onProgress(0.74f + frac * 0.22f, "Extracting weights ($extractedCount files)...")
            }

            currentCoroutineContext().ensureActive()
            onProgress(0.97f, "Verifying ONNX model integrity...")
            if (finalDir.exists()) finalDir.deleteRecursively()
            if (!stagingDir.renameTo(finalDir)) {
                stagingDir.copyRecursively(finalDir, overwrite = true)
                stagingDir.deleteRecursively()
            }

            val resolved = resolveInstalledModel(context, pack.id)
                ?: error("Downloaded archive is missing required ONNX or tokens.txt files.")

            onProgress(1f, "Installed ${pack.title}")
            resolved
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            throw t
        } finally {
            stagingArchive.delete()
        }
    }

    /**
     * Pure JVM `.tar.bz2` extractor using Apache Commons Compress with canonical-path Zip-Slip guard.
     */
    fun extractTarBz2Archive(
        archiveFile: File,
        destDir: File,
        onEntryExtracted: (count: Int) -> Unit = {},
    ) {
        destDir.mkdirs()
        val destCanonical = destDir.canonicalPath + File.separator
        var count = 0
        FileInputStream(archiveFile).use { fis ->
            BufferedInputStream(fis, 65536).use { bis ->
                BZip2CompressorInputStream(bis).use { bzis ->
                    TarArchiveInputStream(bzis).use { tis ->
                        val buffer = ByteArray(65536)
                        var entry = tis.nextEntry
                        while (entry != null) {
                            val outFile = File(destDir, entry.name)
                            val outCanonical = outFile.canonicalPath
                            require(outCanonical.startsWith(destCanonical) || outCanonical == destDir.canonicalPath) {
                                "Blocked unsafe archive entry path: ${entry.name}"
                            }
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos ->
                                    while (true) {
                                        val len = tis.read(buffer)
                                        if (len < 0) break
                                        fos.write(buffer, 0, len)
                                    }
                                }
                            }
                            count++
                            if (count % 15 == 0) onEntryExtracted(count)
                            entry = tis.nextEntry
                        }
                    }
                }
            }
        }
    }
}
