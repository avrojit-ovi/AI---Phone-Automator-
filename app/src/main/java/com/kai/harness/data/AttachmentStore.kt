package com.kai.harness.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID

/**
 * Copies a file the user picked into app-private storage, so a chat message can
 * still show it after the picker's temporary URI expires.
 */
object AttachmentStore {

    private const val MAX_BYTES = 25L * 1024 * 1024

    fun save(context: Context, uri: Uri): ChatAttachment? = runCatching {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty().ifBlank { "application/octet-stream" }
        val name = displayName(context, uri) ?: "file"
        val dir = File(context.filesDir, "attachments").apply { mkdirs() }
        val safeName = name.takeLast(60).replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "${UUID.randomUUID()}-$safeName")
        var copied = 0L
        resolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> copied = input.copyTo(output) }
        } ?: return null
        if (copied > MAX_BYTES || copied == 0L) {
            target.delete()
            return null
        }
        ChatAttachment(name = name, mime = mime, path = target.absolutePath)
    }.getOrNull()

    fun delete(path: String) {
        if (path.isBlank()) return
        runCatching { File(path).takeIf { it.exists() }?.delete() }
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()
}
