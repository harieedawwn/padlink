package app.padlink.data

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import app.padlink.R
import app.padlink.core.Layout
import app.padlink.core.LayoutCodec
import java.io.ByteArrayOutputStream
import java.io.File

class LayoutImportTooLargeException : Exception("Layout file exceeds 256 KB limit")

/**
 * Exports layouts as `.padlink.json` via FileProvider and reads untrusted import URIs
 * with a strict 256 KB size cap.
 */
object LayoutShareHelper {
    const val MAX_IMPORT_BYTES = 256 * 1024
    const val FILE_EXTENSION = ".padlink.json"
    private const val SHARED_DIR = "shared_layouts"
    private const val CHUNK_SIZE = 4096

    fun safeFileName(layoutName: String): String {
        val cleaned = layoutName
            .trim()
            .replace(Regex("[^\\p{L}\\p{N}_-]+"), "_")
            .trim('_')
            .take(48)
            .ifEmpty { "padlink_layout" }
        return cleaned + FILE_EXTENSION
    }

    fun shareAsFile(context: Context, layout: Layout) {
        val dir = File(context.cacheDir, SHARED_DIR)
        if (!dir.exists()) dir.mkdirs()
        // Keep cache tidy by removing older temporary share files.
        dir.listFiles()?.forEach { old ->
            if (old.isFile) old.delete()
        }
        val file = File(dir, safeFileName(layout.name))
        file.writeText(LayoutCodec.encodeSingle(layout), Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_SUBJECT, layout.name)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(layout.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, context.getString(R.string.home_share_chooser))
        context.startActivity(chooser)
    }

    fun readUntrustedUri(contentResolver: ContentResolver, uri: Uri): String {
        val input = contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Empty stream")
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(CHUNK_SIZE)
            var total = 0
            while (true) {
                val read = stream.read(buf)
                if (read < 0) break
                total += read
                if (total > MAX_IMPORT_BYTES) {
                    throw LayoutImportTooLargeException()
                }
                out.write(buf, 0, read)
            }
            if (total == 0) {
                throw IllegalArgumentException("Empty file")
            }
            return out.toByteArray().toString(Charsets.UTF_8)
        }
    }
}
