package app.darlex.workspace.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.nio.charset.StandardCharsets

object FileIo {

    fun writeText(context: Context, uri: Uri, text: String): Boolean {
        return try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(text.toByteArray(StandardCharsets.UTF_8))
                out.flush()
            } != null
        } catch (_: Exception) {
            false
        }
    }

    /** Reads a text file from a SAF uri, capped at maxBytes. Returns null if larger than maxBytes. */
    fun readTextLimited(context: Context, uri: Uri, maxBytes: Int): String? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buf, 0, n)
                }
                String(out.toByteArray(), StandardCharsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun readTextUnlimited(context: Context, uri: Uri, maxBytes: Int = 8 * 1024 * 1024): String? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buf, 0, n)
                }
                String(out.toByteArray(), StandardCharsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun displayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
            uri.lastPathSegment?.substringAfterLast('/') ?: "file.txt"
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/') ?: "file.txt"
        }
    }

    /**
     * v2.5.0 — reads the raw bytes of a picked document right away (while the temporary
     * `content://` grant from OpenDocument is still valid). Returns null when the file is
     * larger than [maxBytes] or cannot be opened.
     */
    fun readBytesLimited(context: Context, uri: Uri, maxBytes: Int): ByteArray? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(32 * 1024)
                var total = 0
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        }
    }
}
