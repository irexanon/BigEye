package com.example.data.local

import android.content.Context
import java.io.File
import java.util.UUID

/**
 * Stores captured HTTP bodies larger than 64 KB as files under filesDir/bodies/
 * so Room SQLite rows remain compact and never hit CursorWindow limits.
 */
class BodyFileStore(context: Context) {

    private val bodiesDir = File(context.filesDir, "bodies").apply { mkdirs() }

    data class StoredBody(
        val inlinePreview: String,
        val fileRef: String,
    )

    fun storeIfLarge(body: String): StoredBody {
        if (body.length <= INLINE_LIMIT_CHARS) {
            return StoredBody(inlinePreview = body, fileRef = "")
        }
        val filename = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.body"
        val file = File(bodiesDir, filename)
        runCatching { file.writeText(body, Charsets.UTF_8) }
        return StoredBody(
            inlinePreview = body.take(PREVIEW_CHARS),
            fileRef = filename,
        )
    }

    fun readFullBody(inlineBody: String, fileRef: String): String {
        if (fileRef.isBlank()) return inlineBody
        val file = File(bodiesDir, fileRef)
        return if (file.exists()) {
            runCatching { file.readText(Charsets.UTF_8) }.getOrDefault(inlineBody)
        } else {
            inlineBody
        }
    }

    fun deleteFile(fileRef: String) {
        if (fileRef.isBlank()) return
        runCatching { File(bodiesDir, fileRef).delete() }
    }

    fun pruneOlderThan(cutoffMs: Long) {
        runCatching {
            bodiesDir.listFiles()?.forEach { file ->
                if (file.lastModified() < cutoffMs) {
                    file.delete()
                }
            }
        }
    }

    fun pruneUnreferenced(referencedFiles: Set<String>) {
        runCatching {
            bodiesDir.listFiles()?.forEach { file ->
                if (file.name !in referencedFiles) {
                    file.delete()
                }
            }
        }
    }

    fun totalSizeBytes(): Long {
        return runCatching {
            bodiesDir.listFiles()?.sumOf { it.length() } ?: 0L
        }.getOrDefault(0L)
    }

    fun clearAll() {
        runCatching {
            bodiesDir.listFiles()?.forEach { it.delete() }
        }
    }

    companion object {
        const val INLINE_LIMIT_CHARS = 65_536
        private const val PREVIEW_CHARS = 4_096
    }
}
