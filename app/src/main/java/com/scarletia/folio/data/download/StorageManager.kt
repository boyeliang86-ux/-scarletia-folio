package com.scarletia.folio.data.download

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.scarletia.folio.domain.model.BookFormat
import com.scarletia.folio.domain.model.WorkType
import java.io.File
import java.security.MessageDigest

class StorageManager(private val context: Context) {
    fun libraryRoot(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
        return File(base, "library").apply { mkdirs() }
    }

    fun categoryDir(workType: WorkType, serial: Boolean, workTitle: String): File {
        val dir = File(libraryRoot(), PathSanitizer.categoryDir(workType, serial) + "/" + PathSanitizer.sanitizeSegment(workTitle))
        dir.mkdirs()
        return dir
    }

    fun targetFile(workType: WorkType, serial: Boolean, workTitle: String, itemTitle: String, format: BookFormat): File {
        val dir = categoryDir(workType, serial, workTitle)
        return PathSanitizer.uniqueFile(dir, itemTitle, PathSanitizer.extensionFor(format))
    }

    fun importCopy(uri: Uri, destDir: File, displayName: String): File {
        destDir.mkdirs()
        val ext = displayName.substringAfterLast('.', "bin").lowercase()
        val dest = PathSanitizer.uniqueFile(destDir, displayName.substringBeforeLast('.'), ext)
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: error("无法读取文件")
        return dest
    }

    fun sha256(file: File): String = DownloadEngine.sha256(file)

    fun sha256(uri: Uri): String {
        val md = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
