package com.ytstudio.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

object MediaStoreHelper {

    fun appMediaDir(context: Context): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "YTStudio")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getMimeType(ext: String): String {
        return when (ext.lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "opus", "ogg" -> "audio/ogg"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "gif" -> "image/gif"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase())
                ?: "application/octet-stream"
        }
    }

    /**
     * Copies [sourceFile] into the public Music/Movies/Pictures "YT Studio" folder via MediaStore
     * so it appears immediately in Samsung Music / Gallery / My Files.
     * Returns a friendly saved location string.
     */
    fun exportToGalleryAndMusic(context: Context, sourceFile: File, isAudio: Boolean): String {
        val ext = sourceFile.extension.lowercase()
        val mime = getMimeType(ext)
        val isGif = ext == "gif"

        val relativeDir = when {
            isGif -> "${Environment.DIRECTORY_PICTURES}/YT Studio"
            isAudio -> "${Environment.DIRECTORY_MUSIC}/YT Studio"
            else -> "${Environment.DIRECTORY_MOVIES}/YT Studio"
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = when {
                isGif -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                isAudio -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { inp -> inp.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            relativeDir
        } else {
            val base = when {
                isGif -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                isAudio -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                else -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            }
            val targetDir = File(base, "YT Studio").apply { mkdirs() }
            val dest = File(targetDir, sourceFile.name)
            sourceFile.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
            relativeDir
        }
    }

    fun copyUriToWorkspace(context: Context, uri: Uri): File {
        val resolver = context.contentResolver
        var displayName = "media_${System.currentTimeMillis()}"
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    c.getString(idx)?.let { displayName = it }
                }
            }
        }
        val cacheDir = File(context.cacheDir, "editor_import").apply { mkdirs() }
        val target = File(cacheDir, sanitizeFilename(displayName.substringBeforeLast('.')) + "." +
            displayName.substringAfterLast('.', "mp4"))
        resolver.openInputStream(uri)?.use { inp ->
            target.outputStream().use { out -> inp.copyTo(out) }
        } ?: throw IllegalStateException("선택한 파일을 읽을 수 없습니다.")
        return target
    }

    fun openFileIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = getMimeType(file.extension)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun shareFileIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = getMimeType(file.extension)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "파일 공유하기")
    }
}
