package com.erich.elibrary

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Download = API permission and count, then the PDF is built on the phone from the book's text. */
object PdfExport {

    /** Returns where the PDF was saved. Throws the API's own error (limit reached, text unavailable...). */
    suspend fun downloadBook(context: Context, book: Book): Uri {
        Repo.download(book) // checks the limit, confirms the text exists, counts the download
        val text = ApiClient.api.bookText(book.id)
        return withContext(Dispatchers.IO) { save(context, text) }
    }

    private fun save(context: Context, t: BookText): Uri {
        val name = BookFormat.fileName(t.title)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 10+: goes straight into the Downloads folder, no permission needed.
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create the file in Downloads.")
            try {
                val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("Could not write the file.")
                out.use { PdfBuilder.write(t.title, t.author, t.text, it) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                resolver.delete(uri, null, null) // do not leave a half-written file behind
                throw e
            }
            return uri
        }

        // Android 9 and older: the app's own Documents folder, opened through the FileProvider.
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "").apply { mkdirs() }
        val file = File(dir, name)
        file.outputStream().use { PdfBuilder.write(t.title, t.author, t.text, it) }
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    /** An intent that opens the saved PDF in whatever PDF viewer the phone has. */
    fun viewIntent(uri: Uri): Intent =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
