package com.example.core.media

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File
import java.util.Locale

enum class AudioExportFormat(
    val label: String,
    val badge: String,
    val ytDlpFormat: String,
    val ext: String,
    val mimeType: String,
    val supportsMetadataEmbed: Boolean,
    val supportsThumbnailEmbed: Boolean,
) {
    MP3(
        label = "MP3",
        badge = "Universal",
        ytDlpFormat = "mp3",
        ext = "mp3",
        mimeType = "audio/mpeg",
        supportsMetadataEmbed = true,
        supportsThumbnailEmbed = true,
    ),
    M4A(
        label = "M4A (AAC)",
        badge = "Crisp",
        ytDlpFormat = "m4a",
        ext = "m4a",
        mimeType = "audio/mp4",
        supportsMetadataEmbed = true,
        supportsThumbnailEmbed = true,
    ),
    FLAC(
        label = "FLAC",
        badge = "Lossless",
        ytDlpFormat = "flac",
        ext = "flac",
        mimeType = "audio/flac",
        supportsMetadataEmbed = true,
        supportsThumbnailEmbed = true,
    ),
    WAV(
        label = "WAV",
        badge = "Studio PCM",
        ytDlpFormat = "wav",
        ext = "wav",
        mimeType = "audio/wav",
        supportsMetadataEmbed = false,
        supportsThumbnailEmbed = false,
    ),
    OPUS(
        label = "OPUS",
        badge = "High Eff.",
        ytDlpFormat = "opus",
        ext = "opus",
        mimeType = "audio/opus",
        supportsMetadataEmbed = true,
        supportsThumbnailEmbed = true,
    ),
    OGG(
        label = "OGG Vorbis",
        badge = "Open",
        ytDlpFormat = "vorbis",
        ext = "ogg",
        mimeType = "audio/ogg",
        supportsMetadataEmbed = true,
        supportsThumbnailEmbed = false,
    ),
}

enum class AudioExportQuality(
    val label: String,
    val ytDlpQualityArg: String,
    val subtitle: String,
) {
    BEST("Best Quality", "0", "320k / V0 / Lossless"),
    HIGH("High (192 kbps)", "192K", "Balanced size & clarity"),
    COMPACT("Compact (128 kbps)", "128K", "Smaller file footprint"),
}

object AudioExportHelper {

    /**
     * Pure JVM-testable builder returning the exact yt-dlp CLI flags for full-length
     * audio extraction and transcoding across any supported [AudioExportFormat].
     */
    fun buildYtDlpAudioExtractionArgs(
        format: AudioExportFormat,
        quality: AudioExportQuality,
        embedMetadataAndArt: Boolean,
        hasFfmpeg: Boolean,
    ): List<Pair<String, String?>> {
        val args = mutableListOf<Pair<String, String?>>()
        args += "-f" to "bestaudio/best"
        if (hasFfmpeg) {
            args += "-x" to null
            args += "--audio-format" to format.ytDlpFormat
            args += "--audio-quality" to quality.ytDlpQualityArg
            if (embedMetadataAndArt && format.supportsMetadataEmbed) {
                args += "--embed-metadata" to null
            }
            if (embedMetadataAndArt && format.supportsThumbnailEmbed) {
                args += "--embed-thumbnail" to null
            }
        }
        return args
    }

    /**
     * Resolves an audio-appropriate MIME type when exporting to `MediaStore.Audio.Media`,
     * avoiding `video/webm` rejections when yt-dlp falls back to audio-only WebM/Opus streams.
     */
    fun inferAudioMimeType(ext: String): String = when (ext.trim().lowercase(Locale.US)) {
        "webm", "weba" -> "audio/webm"
        "m4a", "aac", "mp4" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "opus" -> "audio/opus"
        "ogg", "oga" -> "audio/ogg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        else -> YoutubeDlMediaEngine.inferMimeFromExtension(ext)
    }

    /**
     * Saves an extracted or downloaded audio file into public `Music/Clipper` via MediaStore,
     * automatically falling back to `Downloads/Clipper` if an OEM MediaStore rejects a container
     * extension (e.g., `.opus` or `.ogg`).
     */
    fun saveAudioToDevice(
        context: Context,
        sourceFile: File,
        displayBaseName: String,
        format: AudioExportFormat,
        actualExt: String? = null,
    ): SavedMediaResult {
        val ext = actualExt?.trim()?.lowercase(Locale.US)?.ifBlank { format.ext } ?: format.ext
        val safeBase = MediaStoreSaver.sanitizeFileName(displayBaseName).take(76)
        val fileName = if (safeBase.endsWith(".$ext", ignoreCase = true)) safeBase else "$safeBase.$ext"
        val mimeType = inferAudioMimeType(ext)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                return MediaStoreSaver.saveFileToGallery(
                    context = context,
                    sourceFile = sourceFile,
                    displayName = fileName,
                    mimeType = mimeType,
                    category = SaveCategory.AUDIO,
                )
            }
            return MediaStoreSaver.saveFileToGallery(
                context = context,
                sourceFile = sourceFile,
                displayName = fileName,
                mimeType = mimeType,
                category = SaveCategory.DOCUMENT,
            )
        }

        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        val clipperDir = File(musicDir, "Clipper").apply { mkdirs() }
        val destFile = File(clipperDir, fileName)
        sourceFile.copyTo(destFile, overwrite = true)
        return SavedMediaResult(
            uri = android.net.Uri.fromFile(destFile),
            displayName = destFile.name,
            sizeBytes = destFile.length(),
            locationLabel = "Music/Clipper/${destFile.name}",
        )
    }
}
