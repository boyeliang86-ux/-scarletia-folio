package com.scarletia.folio.reader

import com.scarletia.folio.data.reader.CbzParser
import com.scarletia.folio.data.reader.EpubParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ReaderParserTest {
    @Test
    fun epubSpineExtractsChapterText() {
        val file = File.createTempFile("folio", ".epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("mimetype")); zip.write("application/epub+zip".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("META-INF/container.xml"))
            zip.write("""<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("OEBPS/content.opf"))
            zip.write(
                """
                <package>
                  <manifest>
                    <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine><itemref idref="c1"/></spine>
                </package>
                """.trimIndent().toByteArray(),
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("OEBPS/ch1.xhtml"))
            zip.write("<html><head><title>第一章</title></head><body><p>夜空下的书阁。</p></body></html>".toByteArray())
            zip.closeEntry()
        }
        val chapters = EpubParser.parse(file)
        assertEquals(1, chapters.size)
        assertTrue(chapters[0].text.contains("夜空下的书阁"))
        file.delete()
    }

    @Test
    fun cbzListsImagesInNaturalOrder() {
        val file = File.createTempFile("folio", ".cbz")
        ZipOutputStream(file.outputStream()).use { zip ->
            listOf("10.jpg", "2.jpg", "1.jpg").forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00))
                zip.closeEntry()
            }
        }
        val names = CbzParser.listImages(file)
        assertEquals(listOf("1.jpg", "2.jpg", "10.jpg"), names)
        file.delete()
    }
}
