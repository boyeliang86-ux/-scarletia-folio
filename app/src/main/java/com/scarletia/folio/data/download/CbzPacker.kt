package com.scarletia.folio.data.download

import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object CbzPacker {
    fun pack(images: List<ByteArray>, dest: File) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.absolutePath + ".part")
        ZipOutputStream(tmp.outputStream()).use { zip ->
            images.forEachIndexed { index, bytes ->
                val ext = FileMagic.imageExt(bytes) ?: "jpg"
                val name = "%04d.%s".format(index + 1, ext)
                val entry = ZipEntry(name)
                entry.method = ZipEntry.STORED
                entry.size = bytes.size.toLong()
                entry.compressedSize = bytes.size.toLong()
                val crc = CRC32()
                crc.update(bytes)
                entry.crc = crc.value
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        if (!FileMagic.isCbz(tmp)) {
            tmp.delete()
            error("CBZ 校验失败")
        }
        DownloadEngine.atomicMove(tmp, dest)
    }
}
