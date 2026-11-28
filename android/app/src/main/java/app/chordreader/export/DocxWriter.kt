package app.chordreader.export

import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes a Word (.docx) file by hand.
 * A .docx is just a zip with a few XML files, so no big library is needed in the app.
 * Chords + words use Courier New (fixed width) so each chord stays above its word.
 */
object DocxWriter {
    private const val TEAL = "0F7F81"
    private const val GREY = "5F6670"
    private const val COLS = 48            // about one A4 line at 11 pt with 2 cm margins

    /** picturePng = image of the chord pictures (or null); size in points. */
    fun write(song: ExportSong, picturePng: ByteArray?, picWpt: Float, picHpt: Float, file: File) {
        file.outputStream().use { write(song, picturePng, picWpt, picHpt, it) }
    }

    fun write(song: ExportSong, picturePng: ByteArray?, picWpt: Float, picHpt: Float, os: OutputStream) {
        val body = StringBuilder()
        body.append(para(song.title, bold = true, size = 32))
        if (song.info.isNotBlank()) body.append(para(song.info, color = GREY, size = 20, after = 160))
        if (picturePng != null) body.append(image(picWpt, picHpt))
        for (p in song.parts) when (p) {
            is Part.Label -> body.append(para("[${p.text}]", bold = true, color = GREY, size = 20, before = 160))
            is Part.Chords -> body.append(para(p.chords.joinToString("   "), bold = true, color = TEAL, mono = true, after = 120))
            is Part.Words -> {
                // one invisible table row per printed line: each cell = chord on top, word under it,
                // so the chord stays over its word in any font (Thai letters are narrower than Courier)
                val groups = PlainLayout.wrapGroups(p.words, COLS)
                groups.forEachIndexed { i, g ->
                    body.append(wordTable(g))
                    body.append(para("", size = 4, after = if (i == groups.lastIndex) 100 else 0))
                }
            }
            is Part.Bars -> PlainLayout.barLines(p.bars).forEach {
                body.append(para(it, bold = true, color = TEAL, mono = true, after = 60))
            }
        }

        val doc = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="567" w:footer="567" w:gutter="0"/></w:sectPr></w:body></w:document>"""

        val types = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="png" ContentType="image/png"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>"""

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""

        val docRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            (if (picturePng != null) """<Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/chords.png"/>""" else "") +
            "</Relationships>"

        ZipOutputStream(os).use { z ->
            fun put(name: String, bytes: ByteArray) {
                z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry()
            }
            put("[Content_Types].xml", types.toByteArray())
            put("_rels/.rels", rels.toByteArray())
            put("word/document.xml", doc.toByteArray())
            put("word/_rels/document.xml.rels", docRels.toByteArray())
            if (picturePng != null) put("word/media/chords.png", picturePng)
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").filter { it == '\t' || it >= ' ' }

    /** size in half-points (22 = 11 pt); before/after in twentieths of a point. */
    private fun para(text: String, bold: Boolean = false, color: String? = null, size: Int = 22,
                     mono: Boolean = false, before: Int = 0, after: Int = 0): String {
        val font = if (mono) """<w:rFonts w:ascii="Courier New" w:hAnsi="Courier New" w:cs="Courier New" w:eastAsia="Courier New"/>""" else ""
        val rpr = font + (if (bold) "<w:b/>" else "") + (color?.let { """<w:color w:val="$it"/>""" } ?: "") +
            """<w:sz w:val="$size"/><w:szCs w:val="$size"/>"""
        return """<w:p><w:pPr><w:spacing w:before="$before" w:after="$after" w:line="240" w:lineRule="auto"/></w:pPr>""" +
            """<w:r><w:rPr>$rpr</w:rPr><w:t xml:space="preserve">${esc(text)}</w:t></w:r></w:p>"""
    }

    private fun wordTable(words: List<Pair<String, String>>): String {
        val grid = words.joinToString("") { (c, w) ->
            """<w:gridCol w:w="${(maxOf(PlainLayout.cols(w), PlainLayout.cols(c)) + 1) * 150}"/>"""
        }
        val cells = words.joinToString("") { (c, w) ->
            """<w:tc><w:tcPr><w:tcW w:w="0" w:type="auto"/><w:noWrap/></w:tcPr>""" +
                cellPara(c, bold = true, color = TEAL) + cellPara(w) + "</w:tc>"
        }
        return """<w:tbl><w:tblPr><w:tblW w:w="0" w:type="auto"/><w:tblLayout w:type="autofit"/>""" +
            """<w:tblCellMar><w:top w:w="0" w:type="dxa"/><w:left w:w="0" w:type="dxa"/><w:bottom w:w="0" w:type="dxa"/><w:right w:w="110" w:type="dxa"/></w:tblCellMar>""" +
            """</w:tblPr><w:tblGrid>$grid</w:tblGrid><w:tr>$cells</w:tr></w:tbl>"""
    }

    private fun cellPara(text: String, bold: Boolean = false, color: String? = null): String {
        val rpr = (if (bold) "<w:b/>" else "") + (color?.let { """<w:color w:val="$it"/>""" } ?: "") +
            """<w:sz w:val="22"/><w:szCs w:val="24"/>"""
        return """<w:p><w:pPr><w:spacing w:before="0" w:after="0" w:line="240" w:lineRule="auto"/></w:pPr>""" +
            """<w:r><w:rPr>$rpr</w:rPr><w:t xml:space="preserve">${esc(text)}</w:t></w:r></w:p>"""
    }

    private fun image(wPt: Float, hPt: Float): String {
        val cx = (wPt * 12700).toLong()       // 1 pt = 12700 EMU
        val cy = (hPt * 12700).toLong()
        return """<w:p><w:pPr><w:spacing w:after="160"/></w:pPr><w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="$cx" cy="$cy"/><wp:docPr id="1" name="Chord pictures"/><a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:pic><pic:nvPicPr><pic:cNvPr id="1" name="chords.png"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed="rIdImg1"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"""
    }
}
