package com.example.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExcelRosterParserTest {

    @Test
    fun parseStream_xlsxWithHeadersAndSharedStrings_returnsStudents() {
        val xlsxBytes = buildMinimalXlsx(
            sharedStrings = listOf(
                "Nom complet",
                "Code Massar",
                "Salma El Amrani",
                "K135792468",
                "Youssef Benali",
                "d987654321"
            ),
            rows = listOf(
                listOf("0", "1"),
                listOf("2", "3"),
                listOf("4", "5")
            )
        )

        val result = ExcelRosterParser.parseStream(ByteArrayInputStream(xlsxBytes))
        assertTrue("Expected Success, got $result", result is ExcelParseResult.Success)
        val students = (result as ExcelParseResult.Success).students
        assertEquals(2, students.size)
        assertEquals("Salma El Amrani", students[0].fullName)
        assertEquals("K135792468", students[0].massarNumber)
        assertFalse(students[0].generatedMassar)
        assertEquals("Youssef Benali", students[1].fullName)
        assertEquals("D987654321", students[1].massarNumber)
    }

    @Test
    fun parseStream_xlsxSecondSheetWithMetadataRowsAndPhoneticRun_extractsStudents() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            val strings = listOf(
                "Ministère de l'Éducation Nationale",
                "Académie Régionale",
                "N° d'ordre",
                "Code élève",
                "Nom et Prénom",
                "K246813579",
                "Hiba Mansouri"
            )
            val sstXml = buildString {
                append("""<?xml version="1.0" encoding="UTF-8"?>""")
                append("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                strings.forEachIndexed { idx, s ->
                    if (idx == 6) {
                        append("<si><t>$s</t><rPh sb=\"0\" eb=\"2\"><t>IGNORED_RUBY</t></rPh></si>")
                    } else {
                        append("<si><t>$s</t></si>")
                    }
                }
                append("</sst>")
            }
            zos.write(sstXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // Sheet 1 is only an empty summary banner
            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zos.write(
                """<?xml version="1.0" encoding="UTF-8"?><worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c></row></sheetData></worksheet>"""
                    .toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()

            // Sheet 2 has 15 metadata lines before the actual header row
            zos.putNextEntry(ZipEntry("xl/worksheets/sheet2.xml"))
            val sheet2 = buildString {
                append("""<?xml version="1.0" encoding="UTF-8"?><worksheet><sheetData>""")
                for (r in 1..15) {
                    append("<row r=\"$r\"><c r=\"A$r\" t=\"s\"><v>1</v></c></row>")
                }
                append("<row r=\"16\"><c r=\"A16\" t=\"s\"><v>2</v></c><c r=\"B16\" t=\"s\"><v>3</v></c><c r=\"C16\" t=\"s\"><v>4</v></c></row>")
                append("<row r=\"17\"><c r=\"A17\"><v>1</v></c><c r=\"B17\" t=\"s\"><v>5</v></c><c r=\"C17\" t=\"s\"><v>6</v></c></row>")
                append("</sheetData></worksheet>")
            }
            zos.write(sheet2.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val result = ExcelRosterParser.parseStream(ByteArrayInputStream(out.toByteArray()))
        assertTrue("Expected Success, got $result", result is ExcelParseResult.Success)
        val students = (result as ExcelParseResult.Success).students
        assertEquals(1, students.size)
        assertEquals("Hiba Mansouri", students[0].fullName)
        assertEquals("K246813579", students[0].massarNumber)
    }

    @Test
    fun parseStream_binaryBiff8Xls_extractsStudents() {
        val xlsBytes = buildMinimalBiff8Xls(
            strings = listOf(
                "Royaume du Maroc",
                "Code Massar",
                "Nom et Prénom",
                "R112233445",
                "Othmane Bennani",
                "J998877665",
                "Meryem Alami"
            ),
            cells = listOf(
                Triple(0, 0, 0),
                Triple(2, 0, 1),
                Triple(2, 1, 2),
                Triple(3, 0, 3),
                Triple(3, 1, 4),
                Triple(4, 0, 5),
                Triple(4, 1, 6)
            )
        )

        val result = ExcelRosterParser.parseStream(ByteArrayInputStream(xlsBytes))
        assertTrue("Expected Success for binary BIFF8 .xls, got $result", result is ExcelParseResult.Success)
        val students = (result as ExcelParseResult.Success).students
        assertEquals(2, students.size)
        assertEquals("Othmane Bennani", students[0].fullName)
        assertEquals("R112233445", students[0].massarNumber)
        assertEquals("Meryem Alami", students[1].fullName)
        assertEquals("J998877665", students[1].massarNumber)
    }

    @Test
    fun parseStream_semicolonCsvWithTitleBannerAndWindows1252_parsesCorrectly() {
        val csv = """
            Liste officielle des élèves - 2ème Bac SVT
            N°;Code Massar;Nom & Prénom
            1;G123456789;Zineb El Idrissi
            2;M555666777;Tariq Chraibi
        """.trimIndent()

        val win1252 = runCatching { Charset.forName("windows-1252") }.getOrElse { Charsets.ISO_8859_1 }
        val result = ExcelRosterParser.parseStream(ByteArrayInputStream(csv.toByteArray(win1252)))
        assertTrue("Expected Success, got $result", result is ExcelParseResult.Success)
        val students = (result as ExcelParseResult.Success).students
        assertEquals(2, students.size)
        assertEquals("Zineb El Idrissi", students[0].fullName)
        assertEquals("G123456789", students[0].massarNumber)
        assertEquals("Tariq Chraibi", students[1].fullName)
        assertEquals("M555666777", students[1].massarNumber)
    }

    @Test
    fun parseStream_semicolonCsvWithoutMassar_generatesNormalizedMassarIds() {
        val csv = """
            Nom complet
            Amina Tazi
            Karim Idrissi
        """.trimIndent()

        val result = ExcelRosterParser.parseStream(ByteArrayInputStream(csv.toByteArray(Charsets.UTF_8)))
        assertTrue(result is ExcelParseResult.Success)
        val students = (result as ExcelParseResult.Success).students
        assertEquals(2, students.size)
        assertEquals("Amina Tazi", students[0].fullName)
        assertTrue(students[0].generatedMassar)
        assertTrue(students[0].massarNumber.startsWith("M"))
        assertEquals("Karim Idrissi", students[1].fullName)
        assertTrue(students[1].generatedMassar)
    }

    @Test
    fun parseStream_semicolonCsvWithMassarAndSplitNames_parsesCorrectly() {
        val csv = """
            Massar;Nom;Prénom
            R123456789;Berrada;Nizar
            J555666777;Chraibi;Hajar
        """.trimIndent()

        val result = ExcelRosterParser.parseStream(ByteArrayInputStream(csv.toByteArray(Charsets.UTF_8)))
        assertTrue(result is ExcelParseResult.Success)
        val students = (result as ExcelParseResult.Success).students
        assertEquals(2, students.size)
        assertEquals("Nizar Berrada", students[0].fullName)
        assertEquals("R123456789", students[0].massarNumber)
        assertEquals("Hajar Chraibi", students[1].fullName)
        assertEquals("J555666777", students[1].massarNumber)
    }

    @Test
    fun parseStream_htmlTableXlsWithEntities_parsesStudents() {
        val html = """
            <html><body><table>
              <tr><th>N&deg;</th><th>Pr&eacute;nom</th><th>Nom</th><th>Massar</th></tr>
              <tr><td>1</td><td>Laila</td><td>Mansouri</td><td>G444555666</td></tr>
            </table></body></html>
        """.trimIndent()

        val result = ExcelRosterParser.parseStream(ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)))
        assertTrue(result is ExcelParseResult.Success)
        val students = (result as ExcelParseResult.Success).students
        assertEquals(1, students.size)
        assertEquals("Laila Mansouri", students[0].fullName)
        assertEquals("G444555666", students[0].massarNumber)
    }

    @Test
    fun parseStream_corruptBinaryXlsHeader_returnsUnsupportedError() {
        val oleHeader = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
        )
        val result = ExcelRosterParser.parseStream(ByteArrayInputStream(oleHeader))
        assertEquals(
            ExcelParseResult.Error(ExcelParseErrorReason.BINARY_XLS_UNSUPPORTED),
            result
        )
    }

    private fun buildMinimalXlsx(sharedStrings: List<String>, rows: List<List<String>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            val sstXml = buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                sharedStrings.forEach { text ->
                    append("<si><t>").append(text).append("</t></si>")
                }
                append("</sst>")
            }
            zos.write(sstXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            val sheetXml = buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
                rows.forEachIndexed { rIdx, cols ->
                    val rowNum = rIdx + 1
                    append("<row r=\"$rowNum\">")
                    cols.forEachIndexed { cIdx, sIdx ->
                        val colLetter = ('A' + cIdx)
                        append("<c r=\"$colLetter$rowNum\" t=\"s\"><v>$sIdx</v></c>")
                    }
                    append("</row>")
                }
                append("</sheetData></worksheet>")
            }
            zos.write(sheetXml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return out.toByteArray()
    }

    private fun buildMinimalBiff8Xls(
        strings: List<String>,
        cells: List<Triple<Int, Int, Int>>
    ): ByteArray {
        fun biffRec(id: Int, payload: ByteArray): ByteArray {
            val buf = ByteBuffer.allocate(4 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            buf.putShort(id.toShort())
            buf.putShort(payload.size.toShort())
            buf.put(payload)
            return buf.array()
        }

        val wbOut = ByteArrayOutputStream()
        // Globals BOF (type 0x0005)
        wbOut.write(
            biffRec(
                0x0809,
                ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                    .putShort(0x0600).putShort(0x0005).array()
            )
        )
        // SST (0x00FC)
        val sstPayload = ByteArrayOutputStream()
        val sstHdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        sstHdr.putInt(cells.size)
        sstHdr.putInt(strings.size)
        sstPayload.write(sstHdr.array())
        strings.forEach { s ->
            val utf16 = s.toByteArray(Charsets.UTF_16LE)
            val strHdr = ByteBuffer.allocate(3).order(ByteOrder.LITTLE_ENDIAN)
            strHdr.putShort(s.length.toShort())
            strHdr.put(0x01) // UTF-16LE
            sstPayload.write(strHdr.array())
            sstPayload.write(utf16)
        }
        wbOut.write(biffRec(0x00FC, sstPayload.toByteArray()))
        // Globals EOF
        wbOut.write(biffRec(0x000A, ByteArray(0)))

        // Worksheet BOF (type 0x0010)
        wbOut.write(
            biffRec(
                0x0809,
                ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                    .putShort(0x0600).putShort(0x0010).array()
            )
        )
        cells.forEach { (r, c, sstIdx) ->
            val cellBuf = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
            cellBuf.putShort(r.toShort())
            cellBuf.putShort(c.toShort())
            cellBuf.putShort(0) // xf
            cellBuf.putInt(sstIdx)
            wbOut.write(biffRec(0x00FD, cellBuf.array())) // LABELSST
        }
        // Worksheet EOF
        wbOut.write(biffRec(0x000A, ByteArray(0)))

        val wbBytes = wbOut.toByteArray()
        val sectorSize = 512
        val wbSectors = ((wbBytes.size + sectorSize - 1) / sectorSize).coerceAtLeast(1)
        // Sector layout: 0 = FAT, 1 = Directory, 2..(2+wbSectors-1) = Workbook (>=4096 cutoff via miniCutoff=0 or large pad)
        val paddedWbSectors = maxOf(wbSectors, 9) // >= 4096 bytes so regular FAT is used cleanly
        val totalSectors = 2 + paddedWbSectors
        val fileBytes = ByteArray(sectorSize * (1 + totalSectors))

        // Header (512 bytes)
        val hdr = ByteBuffer.wrap(fileBytes, 0, 512).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put(
            byteArrayOf(
                0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
                0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
            )
        )
        hdr.position(0x1C)
        hdr.putShort(0xFFFE.toShort()) // byte order
        hdr.putShort(9) // sectorShift = 9 (512)
        hdr.putShort(6) // miniSectorShift = 6 (64)
        hdr.position(0x2C)
        hdr.putInt(1) // numFatSectors
        hdr.putInt(1) // firstDirSector = 1
        hdr.position(0x38)
        hdr.putInt(4096) // miniStreamCutoff
        hdr.putInt(-2) // firstMiniFatSector = ENDOFCHAIN
        hdr.putInt(0)
        hdr.putInt(-2) // firstDifatSector = ENDOFCHAIN
        hdr.putInt(0)
        hdr.position(0x4C)
        hdr.putInt(0) // DIFAT[0] = sector 0 (FAT)
        for (i in 1 until 109) hdr.putInt(-1)

        // Sector 0: FAT
        val fatOff = (0 + 1) * sectorSize
        val fat = ByteBuffer.wrap(fileBytes, fatOff, sectorSize).slice().order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 128) fat.putInt(-1)
        fat.putInt(0 * 4, -3) // FATSECT
        fat.putInt(1 * 4, -2) // DIR end
        for (s in 0 until paddedWbSectors) {
            val secId = 2 + s
            val next = if (s == paddedWbSectors - 1) -2 else secId + 1
            fat.putInt(secId * 4, next)
        }

        // Sector 1: Directory (Root Entry + Workbook)
        val dirOff = (1 + 1) * sectorSize
        fun writeDirEntry(entryIdx: Int, name: String, objType: Int, startSec: Int, size: Int) {
            val base = dirOff + entryIdx * 128
            val nameBytes = (name + "\u0000").toByteArray(Charsets.UTF_16LE)
            System.arraycopy(nameBytes, 0, fileBytes, base, nameBytes.size)
            val entryBuf = ByteBuffer.wrap(fileBytes, base, 128).slice().order(ByteOrder.LITTLE_ENDIAN)
            entryBuf.position(0x40)
            entryBuf.putShort(nameBytes.size.toShort())
            entryBuf.put(objType.toByte())
            entryBuf.position(0x74)
            entryBuf.putInt(startSec)
            entryBuf.putInt(size)
        }
        writeDirEntry(0, "Root Entry", 5, -2, 0)
        writeDirEntry(1, "Workbook", 2, 2, wbBytes.size)

        // Sectors 2+: Workbook stream
        System.arraycopy(wbBytes, 0, fileBytes, (2 + 1) * sectorSize, wbBytes.size)
        return fileBytes
    }
}
