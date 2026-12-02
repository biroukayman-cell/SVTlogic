package com.example.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class PdfClassRosterParserTest {

    @Test
    fun parseBytes_flateCompressedBioterreCredentialPdf_extractsClassJoinCodeAndPasswords() {
        val contentStream = """
            BT
            /F1 15 Tf 24 800 Td (BioTerre SVT - 2eme Bac SVT A) Tj
            0 -16 Td (2eme Bac SVT \225 2025-2026 \225 Page 1/1) Tj
            0 -28 Td (Classe : 2eme Bac SVT A \(2eme Bac SVT\)) Tj
            0 -20 Td (Salma El Amrani) Tj
            0 -14 Td (N° Massar / Identifiant :) Tj
            0 -14 Td (K135792468) Tj
            0 -16 Td (Mot de passe provisoire :) Tj
            0 -14 Td (SvtAb3k9) Tj
            0 -14 Td (Code classe : SVT-OLD998) Tj
            0 -16 Td (Scannez ce QR dans BioTerre SVT apres connexion.) Tj
            0 -28 Td (Classe : 2eme Bac SVT A \(2eme Bac SVT\)) Tj
            0 -20 Td (Youssef Benali) Tj
            0 -14 Td (N° Massar / Identifiant :) Tj
            0 -14 Td (D987654321) Tj
            0 -16 Td (Mot de passe provisoire :) Tj
            0 -14 Td (SvtZq7p2) Tj
            0 -14 Td (Code classe : SVT-OLD998) Tj
            0 -16 Td (Scannez ce QR dans BioTerre SVT apres connexion.) Tj
            ET
        """.trimIndent()

        val pdfBytes = buildMinimalPdfWithStreams(
            streams = listOf(compressFlate(contentStream.toByteArray(Charsets.ISO_8859_1)) to true)
        )

        val result = PdfClassRosterParser.parseBytes(
            bytes = pdfBytes,
            sourceFileName = "BioTerre_2eme_Bac_SVT_A_Acces_Eleves.pdf"
        )

        assertTrue("Expected Success but got $result", result is PdfClassParseResult.Success)
        val draft = (result as PdfClassParseResult.Success).drafts.single()
        assertEquals("2eme Bac SVT A", draft.suggestedClassName)
        assertEquals("2eme Bac SVT", draft.suggestedLevel)
        assertEquals("2025-2026", draft.suggestedAcademicYear)
        assertEquals("SVT-OLD998", draft.suggestedJoinCode)
        assertEquals(2, draft.students.size)

        assertEquals("Salma El Amrani", draft.students[0].fullName)
        assertEquals("K135792468", draft.students[0].massarNumber)
        assertEquals("SvtAb3k9", draft.students[0].provisionalPassword)
        assertFalse(draft.students[0].generatedMassar)

        assertEquals("Youssef Benali", draft.students[1].fullName)
        assertEquals("D987654321", draft.students[1].massarNumber)
        assertEquals("SvtZq7p2", draft.students[1].provisionalPassword)
    }

    @Test
    fun parseBytes_toUnicodeCmapHexStrings_decodesStudentsCleanly() {
        val sampleText = listOf(
            "Classe : 1Bac SE",
            "2024-2025",
            "Nizar Berrada",
            "R123456789"
        )
        val uniqueChars = sampleText.joinToString("").toList().distinct()
        val charToCid = uniqueChars.withIndex().associate { (i, ch) -> ch to (i + 1) }

        val cmapStream = buildString {
            append("/CIDInit /ProcSet findresource begin\n")
            append("12 dict begin begincmap\n")
            append("${uniqueChars.size} beginbfchar\n")
            uniqueChars.forEach { ch ->
                val cidHex = charToCid[ch]!!.toString(16).uppercase().padStart(4, '0')
                val uniHex = ch.code.toString(16).uppercase().padStart(4, '0')
                append("<$cidHex> <$uniHex>\n")
            }
            append("endbfchar\nendcmap\n")
        }

        fun encodeHex(line: String): String = line.toList().joinToString("") { ch ->
            charToCid[ch]!!.toString(16).uppercase().padStart(4, '0')
        }

        val pageStream = buildString {
            append("BT\n")
            sampleText.forEachIndexed { idx, line ->
                val y = 780 - idx * 24
                append("1 0 0 1 30 $y Tm <${encodeHex(line)}> Tj\n")
            }
            append("ET\n")
        }

        val pdfBytes = buildMinimalPdfWithStreams(
            streams = listOf(
                cmapStream.toByteArray(Charsets.ISO_8859_1) to false,
                pageStream.toByteArray(Charsets.ISO_8859_1) to false
            )
        )

        val result = PdfClassRosterParser.parseBytes(pdfBytes, "Liste_1Bac_SE.pdf")
        assertTrue("Expected Success but got $result", result is PdfClassParseResult.Success)
        val draft = (result as PdfClassParseResult.Success).drafts.single()
        assertEquals("1Bac SE", draft.suggestedClassName)
        assertEquals("2024-2025", draft.suggestedAcademicYear)
        assertEquals(1, draft.students.size)
        assertEquals("Nizar Berrada", draft.students[0].fullName)
        assertEquals("R123456789", draft.students[0].massarNumber)
    }

    @Test
    fun parseBytes_tabularListAndQrFallbackMerge_deduplicatesAndRecoversAllStudents() {
        val pageStream = """
            BT
            1 0 0 1 40 780 Tm (Nom complet    Massar) Tj
            1 0 0 1 40 755 Tm (1. Amina Tazi    G444555666) Tj
            1 0 0 1 40 735 Tm (2. Karim Idrissi J777888999) Tj
            ET
        """.trimIndent()

        val pdfBytes = buildMinimalPdfWithStreams(
            streams = listOf(pageStream.toByteArray(Charsets.ISO_8859_1) to false)
        )

        val qrResults = listOf(
            QrScanResult(
                rawText = "BIOTERRE:SVT-QR777|G444555666",
                classToken = "SVT-QR777",
                massarNumber = "G444555666"
            ),
            QrScanResult(
                rawText = "BIOTERRE:SVT-QR777|M112233445",
                classToken = "SVT-QR777",
                massarNumber = "M112233445"
            )
        )

        val result = PdfClassRosterParser.parseBytes(
            bytes = pdfBytes,
            sourceFileName = "Tronc_Commun_3.pdf",
            extraQrPayloads = qrResults
        )

        assertTrue(result is PdfClassParseResult.Success)
        val draft = (result as PdfClassParseResult.Success).drafts.single()
        assertEquals("Tronc Commun 3", draft.suggestedClassName)
        assertEquals("SVT-QR777", draft.suggestedJoinCode)
        assertEquals(3, draft.students.size)
        assertEquals("Amina Tazi", draft.students[0].fullName)
        assertEquals("Karim Idrissi", draft.students[1].fullName)
        assertEquals("M112233445", draft.students[2].massarNumber)
    }

    @Test
    fun parseBytes_invalidHeaderOrEmptyContent_returnsSpecificError() {
        val notPdf = "hello,not a pdf".toByteArray(Charsets.UTF_8)
        assertEquals(
            PdfClassParseResult.Error(PdfClassParseErrorReason.NOT_A_PDF),
            PdfClassRosterParser.parseBytes(notPdf)
        )

        val emptyPdf = buildMinimalPdfWithStreams(
            streams = listOf("BT 1 0 0 1 40 780 Tm (BioTerre SVT) Tj ET".toByteArray() to false)
        )
        assertEquals(
            PdfClassParseResult.Error(PdfClassParseErrorReason.EMPTY_OR_NO_STUDENTS),
            PdfClassRosterParser.parseBytes(emptyPdf)
        )
    }

    @Test
    fun parseBytes_perFontToUnicodeCmaps_disambiguatesSharedCidsAcrossFonts() {
        // Both Font F1 and F2 map CID <0001>/<0002>, etc., to different characters.
        val f1Text = "Classe : 2Bac SVT B\n2025-2026\n"
        val f2Text = "Salma Bennani\nK112233445\n"

        val f1Chars = f1Text.toList().distinct()
        val f2Chars = f2Text.toList().distinct()
        val f1Map = f1Chars.withIndex().associate { (i, c) -> c to (i + 1) }
        val f2Map = f2Chars.withIndex().associate { (i, c) -> c to (i + 1) }

        fun buildCmap(chars: List<Char>, map: Map<Char, Int>): ByteArray = buildString {
            append("/CIDInit /ProcSet findresource begin\nbegincmap\n")
            append("${chars.size} beginbfchar\n")
            chars.forEach { ch ->
                val cid = map[ch]!!.toString(16).uppercase().padStart(4, '0')
                val uni = ch.code.toString(16).uppercase().padStart(4, '0')
                append("<$cid> <$uni>\n")
            }
            append("endbfchar\nendcmap\n")
        }.toByteArray(Charsets.ISO_8859_1)

        fun encodeHex(text: String, map: Map<Char, Int>): String =
            text.toList().joinToString("") { map[it]!!.toString(16).uppercase().padStart(4, '0') }

        val contentStream = buildString {
            append("BT\n")
            append("/F1 12 Tf 1 0 0 1 30 780 Tm <${encodeHex("Classe : 2Bac SVT B", f1Map)}> Tj\n")
            append("/F1 12 Tf 1 0 0 1 30 760 Tm <${encodeHex("2025-2026", f1Map)}> Tj\n")
            append("/F2 12 Tf 1 0 0 1 30 730 Tm <${encodeHex("Salma Bennani", f2Map)}> Tj\n")
            append("/F2 12 Tf 1 0 0 1 30 710 Tm <${encodeHex("K112233445", f2Map)}> Tj\n")
            append("ET\n")
        }.toByteArray(Charsets.ISO_8859_1)

        // Object layout:
        // 1: Page with /Resources << /Font << /F1 2 0 R /F2 3 0 R >> >> /Contents 6 0 R
        // 2: Font F1 with /ToUnicode 4 0 R
        // 3: Font F2 with /ToUnicode 5 0 R
        // 4: CMap F1
        // 5: CMap F2
        // 6: Content stream
        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray(Charsets.ISO_8859_1))
        out.write("1 0 obj\n<< /Type /Page /Resources << /Font << /F1 2 0 R /F2 3 0 R >> >> /Contents 6 0 R >>\nendobj\n".toByteArray(Charsets.ISO_8859_1))
        out.write("2 0 obj\n<< /Type /Font /Subtype /Type0 /ToUnicode 4 0 R >>\nendobj\n".toByteArray(Charsets.ISO_8859_1))
        out.write("3 0 obj\n<< /Type /Font /Subtype /Type0 /ToUnicode 5 0 R >>\nendobj\n".toByteArray(Charsets.ISO_8859_1))
        val cmap1 = buildCmap(f1Chars, f1Map)
        out.write("4 0 obj\n<< /Length ${cmap1.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
        out.write(cmap1)
        out.write("\nendstream\nendobj\n".toByteArray(Charsets.ISO_8859_1))
        val cmap2 = buildCmap(f2Chars, f2Map)
        out.write("5 0 obj\n<< /Length ${cmap2.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
        out.write(cmap2)
        out.write("\nendstream\nendobj\n".toByteArray(Charsets.ISO_8859_1))
        out.write("6 0 obj\n<< /Length ${contentStream.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
        out.write(contentStream)
        out.write("\nendstream\nendobj\n%%EOF\n".toByteArray(Charsets.ISO_8859_1))

        val result = PdfClassRosterParser.parseBytes(out.toByteArray(), "MultiFont.pdf")
        assertTrue("Expected Success but got $result", result is PdfClassParseResult.Success)
        val draft = (result as PdfClassParseResult.Success).drafts.single()
        assertEquals("2Bac SVT B", draft.suggestedClassName)
        assertEquals("2025-2026", draft.suggestedAcademicYear)
        assertEquals(1, draft.students.size)
        assertEquals("Salma Bennani", draft.students[0].fullName)
        assertEquals("K112233445", draft.students[0].massarNumber)
    }

    @Test
    fun parseBytes_beginBfRangeArrayAndUtf16BeBom_decodesStudentsCleanly() {
        val cmapStream = """
            begincmap
            1 beginbfrange
            <0001> <0004> [<004B> <0031> <0032> <0033>]
            endbfrange
            1 beginbfrange
            <0010> <0015> <0034>
            endbfrange
            endcmap
        """.trimIndent()

        // UTF-16BE BOM literal for student name + range-mapped hex string for Massar K123456789
        val utf16NameBytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) +
            "Yassine Fassi".toByteArray(Charsets.UTF_16BE)
        val contentOut = ByteArrayOutputStream()
        contentOut.write("BT 1 0 0 1 30 780 Tm (".toByteArray(Charsets.ISO_8859_1))
        utf16NameBytes.forEach { b ->
            val u = b.toInt() and 0xFF
            if (u == '('.code || u == ')'.code || u == '\\'.code) {
                contentOut.write('\\'.code)
            }
            contentOut.write(u)
        }
        contentOut.write(") Tj\n1 0 0 1 30 755 Tm <0001000200030004001000110012001300140015> Tj\nET\n".toByteArray(Charsets.ISO_8859_1))

        val pdfBytes = buildMinimalPdfWithStreams(
            streams = listOf(
                cmapStream.toByteArray(Charsets.ISO_8859_1) to false,
                contentOut.toByteArray() to false
            )
        )

        val result = PdfClassRosterParser.parseBytes(pdfBytes, "Classe_1Bac_A.pdf")
        assertTrue("Expected Success but got $result", result is PdfClassParseResult.Success)
        val draft = (result as PdfClassParseResult.Success).drafts.single()
        assertEquals(1, draft.students.size)
        assertEquals("Yassine Fassi", draft.students[0].fullName)
        assertEquals("K123456789", draft.students[0].massarNumber)
    }

    private fun compressFlate(raw: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            out.write(buf, 0, count)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun buildMinimalPdfWithStreams(streams: List<Pair<ByteArray, Boolean>>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray(Charsets.ISO_8859_1))
        streams.forEachIndexed { idx, (bytes, isFlate) ->
            val objNum = idx + 1
            val filter = if (isFlate) "/Filter /FlateDecode " else ""
            out.write("$objNum 0 obj\n<< /Length ${bytes.size} $filter>>\nstream\n".toByteArray(Charsets.ISO_8859_1))
            out.write(bytes)
            out.write("\nendstream\nendobj\n".toByteArray(Charsets.ISO_8859_1))
        }
        out.write("%%EOF\n".toByteArray(Charsets.ISO_8859_1))
        return out.toByteArray()
    }
}
