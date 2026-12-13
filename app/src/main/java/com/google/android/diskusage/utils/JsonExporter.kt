package com.google.android.diskusage.utils

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.JsonWriter
import com.google.android.diskusage.filesystem.entity.FileSystemEntry
import com.google.android.diskusage.filesystem.entity.FileSystemEntrySmall
import com.google.android.diskusage.filesystem.entity.FileSystemSuperRoot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

object JsonExporter {

    @JvmStatic
    fun getDisplayName(context: Context, uri: Uri): String {
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Could not query display name for %s", uri)
        }
        return uri.lastPathSegment ?: "JSON"
    }

    @JvmStatic
    fun exportAsync(
        context: Context,
        uri: Uri,
        root: FileSystemSuperRoot,
        targetEntry: FileSystemEntry?,
        scope: CoroutineScope,
        onComplete: (Boolean) -> Unit
    ) {
        scope.launch {
            val success = exportToJson(context, uri, root, targetEntry)
            withContext(Dispatchers.Main) {
                onComplete(success)
            }
        }
    }

    suspend fun exportToJson(
        context: Context,
        uri: Uri,
        root: FileSystemSuperRoot,
        targetEntry: FileSystemEntry? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val entryToExport = targetEntry ?: root.children?.firstOrNull() ?: root
        val blockSize = root.displayBlockSize

        try {
            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                JsonWriter(BufferedWriter(OutputStreamWriter(outputStream, StandardCharsets.UTF_8))).use { writer ->
                    writer.setIndent("  ")
                    writeEntry(writer, entryToExport, blockSize)
                }
            }
            true
        } catch (e: Exception) {
            Timber.e(e, "Failed to export filesystem tree to JSON")
            false
        }
    }

    private fun writeEntry(writer: JsonWriter, entry: FileSystemEntry, blockSize: Long) {
        writer.beginObject()
        writer.name("name").value(entry.name ?: "")
        val sizeBytes = entry.sizeInBlocks * blockSize
        writer.name("sizeBytes").value(sizeBytes)
        writer.name("sizeFormatted").value(entry.sizeString())

        if (entry is FileSystemEntrySmall) {
            writer.name("numFiles").value(entry.numFiles.toLong())
        }

        val children = entry.children
        if (!children.isNullOrEmpty()) {
            writer.name("children")
            writer.beginArray()
            for (child in children) {
                if (child != null) {
                    writeEntry(writer, child, blockSize)
                }
            }
            writer.endArray()
        }
        writer.endObject()
    }
}