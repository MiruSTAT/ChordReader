package app.chordreader.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import app.chordreader.music.Chords
import app.chordreader.music.GuitarShapes
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Makes PDF / PNG / Word files of a song on the phone (no PC needed) and opens the Share menu.
 *
 * One page layout (A4, 595 x 842 points) is drawn with Android's Canvas, then
 *  - PDF: each page drawn into PdfDocument
 *  - PNG: each page drawn into a bitmap at 2x (one image per page)
 *  - Word: text written by DocxWriter, chord pictures added as one image
 */
object Exporter {
    private const val PAGE_W = 595f
    private const val PAGE_H = 842f
    private const val M = 42f                       // page margin
    private const val CW = PAGE_W - 2 * M           // content width
    private const val TOP_ROOM = 24f                // footer room

    private val TEAL = Color.rgb(0x0F, 0x7F, 0x81)
    private val INK = Color.rgb(0x1B, 0x1F, 0x23)
    private val GREY = Color.rgb(0x5F, 0x66, 0x70)
    private val LINE = Color.rgb(0xC8, 0xCB, 0xC6)

    private fun paint(size: Float, color: Int = INK, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private val pTitle = paint(20f, INK, true)
    private val pInfo = paint(11f, GREY)
    private val pLabel = paint(10.5f, GREY, true)
    private val pChord = paint(12f, TEAL, true)
    private val pWord = paint(13f, INK)
    private val pSmall = paint(9f, GREY)
    private val pName = paint(12f, INK, true)

    /** A piece of the page with a fixed height. draw(canvas, top) draws it at y = top. */
    private class Block(val h: Float, val draw: (Canvas, Float) -> Unit)

    // ------------------------------------------------------------ layout
    private fun blocks(song: ExportSong, pics: Boolean, instrument: String): List<Block> {
        val out = ArrayList<Block>()
        out.add(Block(30f) { c, y -> c.drawText(fit(song.title, pTitle, CW), M, y + 20f, pTitle) })
        if (song.info.isNotBlank()) out.add(Block(22f) { c, y -> c.drawText(song.info, M, y + 12f, pInfo) })
        if (pics) out.addAll(pictureBlocks(song, instrument))
        out.add(Block(6f) { _, _ -> })
        for (p in song.parts) when (p) {
            is Part.Label -> out.add(Block(20f) { c, y -> c.drawText("[${p.text}]", M, y + 15f, pLabel) })
            is Part.Chords -> flow(p.chords.map { it to "" }, chordsOnly = true).forEach { out.add(it) }
            is Part.Words -> flow(p.words, chordsOnly = false).forEach { out.add(it) }
            is Part.Bars -> p.bars.chunked(4).forEach { out.add(barBlock(it)) }
        }
        return out
    }

    private fun fit(s: String, p: Paint, w: Float): String {
        if (p.measureText(s) <= w) return s
        var t = s
        while (t.isNotEmpty() && p.measureText("$t…") > w) t = t.dropLast(1)
        return "$t…"
    }

    /** Lay words out left to right, chord above each word; wrap to new lines. */
    private fun flow(words: List<Pair<String, String>>, chordsOnly: Boolean): List<Block> {
        val lines = ArrayList<List<Triple<Float, String, String>>>()      // (x, chord, word)
        var cur = ArrayList<Triple<Float, String, String>>()
        var x = 0f
        val gapWord = pWord.measureText(" ")
        for ((chord, word) in words) {
            val w = maxOf(pWord.measureText(word) + gapWord, if (chord.isNotEmpty()) pChord.measureText(chord) + 10f else 0f,
                if (chordsOnly) 30f else 0f)
            if (cur.isNotEmpty() && x + w > CW) { lines.add(cur); cur = ArrayList(); x = 0f }
            cur.add(Triple(x, chord, word))
            x += w
        }
        if (cur.isNotEmpty()) lines.add(cur)
        return lines.mapIndexed { i, line ->
            val hasChord = line.any { it.second.isNotEmpty() }
            val chordH = if (hasChord || chordsOnly) 15f else 0f
            val wordH = if (chordsOnly) 0f else 18f
            val after = if (i == lines.lastIndex) 8f else 2f
            Block(chordH + wordH + after) { c, y ->
                line.forEach { (lx, ch, w) ->
                    if (ch.isNotEmpty()) c.drawText(ch, M + lx, y + 12f, pChord)
                    if (!chordsOnly) c.drawText(w, M + lx, y + chordH + 14f, pWord)
                }
            }
        }
    }

    /** One line of up to 4 bars, each beat a slot, chord written where it changes. */
    private fun barBlock(bars: List<List<String?>>): Block = Block(30f) { c, y ->
        val bw = CW / 4f
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LINE; strokeWidth = 1f }
        bars.forEachIndexed { b, cells ->
            val x0 = M + b * bw
            c.drawLine(x0, y + 4f, x0, y + 24f, line)
            val slot = bw / cells.size.coerceAtLeast(1)
            cells.forEachIndexed { k, cell ->
                val t = when { cell == null -> ""; cell.isEmpty() -> "·"; else -> cell }
                val p = if (cell.isNullOrEmpty()) pSmall else pChord
                c.drawText(fit(t, p, if (cell.isNullOrEmpty()) slot else bw - k * slot - 4f), x0 + 5f + k * slot, y + 19f, p)
            }
        }
        val xe = M + bars.size * bw
        c.drawLine(xe, y + 4f, xe, y + 24f, line)
    }

    // ------------------------------------------------------------ chord pictures
    private const val GUITAR_W = 62f
    private const val GUITAR_H = 86f
    private const val PIANO_W = 118f
    private const val PIANO_H = 66f

    private fun pictureBlocks(song: ExportSong, instrument: String): List<Block> {
        data class Cell(val w: Float, val h: Float, val draw: (Canvas, Float, Float) -> Unit)
        val cells = ArrayList<Cell>()
        if (instrument != "piano") song.guitar.forEach { n -> cells.add(Cell(GUITAR_W, GUITAR_H) { c, x, y -> drawGuitar(c, n, x, y) }) }
        if (instrument != "guitar") song.piano.forEach { n -> cells.add(Cell(PIANO_W, PIANO_H) { c, x, y -> drawPiano(c, n, x, y) }) }
        val rows = ArrayList<List<Pair<Float, Cell>>>()
        var row = ArrayList<Pair<Float, Cell>>()
        var x = 0f
        for (cell in cells) {
            if (row.isNotEmpty() && x + cell.w > CW) { rows.add(row); row = ArrayList(); x = 0f }
            row.add(x to cell); x += cell.w + 8f
        }
        if (row.isNotEmpty()) rows.add(row)
        return rows.map { r ->
            val h = r.maxOf { it.second.h } + 8f
            Block(h) { c, y -> r.forEach { (cx, cell) -> cell.draw(c, M + cx, y) } }
        }
    }

    private fun drawGuitar(c: Canvas, name: String, x: Float, y: Float) {
        c.drawText(fit(name, pName, GUITAR_W), x + 4f, y + 12f, pName)
        val shape = GuitarShapes.shapeFor(name) ?: run { c.drawText("no shape", x + 4f, y + 40f, pSmall); return }
        val played = shape.filter { it > 0 }
        val base = if ((played.maxOrNull() ?: 0) <= 4) 1 else (played.minOrNull() ?: 1)
        val left = x + 12f
        val top = y + 28f
        val w = 40f
        val h = 52f
        val sGap = w / 5f
        val fGap = h / 4f
        val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREY; strokeWidth = 0.8f; style = Paint.Style.STROKE }
        c.drawLine(left, top, left + w, top, Paint(thin).apply { color = INK; strokeWidth = if (base == 1) 2.5f else 0.8f })
        for (f in 1..4) c.drawLine(left, top + f * fGap, left + w, top + f * fGap, thin)
        for (s in 0..5) c.drawLine(left + s * sGap, top, left + s * sGap, top + h, thin)
        if (base > 1) c.drawText("${base}fr", x, top + 9f, pSmall)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEAL }
        shape.forEachIndexed { s, fret ->
            val sx = left + s * sGap
            val my = top - 6f
            when {
                fret < 0 -> { c.drawLine(sx - 2.5f, my - 2.5f, sx + 2.5f, my + 2.5f, thin); c.drawLine(sx - 2.5f, my + 2.5f, sx + 2.5f, my - 2.5f, thin) }
                fret == 0 -> c.drawCircle(sx, my, 2.5f, thin)
                else -> c.drawCircle(sx, top + ((fret - base).coerceIn(0, 3) + 0.5f) * fGap, minOf(sGap, fGap) * 0.36f, dot)
            }
        }
    }

    private val WHITE_PC = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    private val BLACK_AFTER = mapOf(0 to 1, 1 to 3, 3 to 6, 4 to 8, 5 to 10)

    private fun drawPiano(c: Canvas, name: String, x: Float, y: Float) {
        c.drawText(fit(name, pName, PIANO_W), x + 2f, y + 12f, pName)
        val lit = Chords.pianoKeys(name)?.toSet() ?: run { c.drawText("no notes", x + 2f, y + 40f, pSmall); return }
        val top = y + 18f
        val whites = 14
        val ww = PIANO_W / whites
        val kh = 44f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREY; style = Paint.Style.STROKE; strokeWidth = 0.6f }
        for (i in 0 until whites) {
            val key = (i / 7) * 12 + WHITE_PC[i % 7]
            fill.color = if (key in lit) TEAL else Color.WHITE
            val r = RectF(x + i * ww, top, x + (i + 1) * ww, top + kh)
            c.drawRect(r, fill); c.drawRect(r, edge)
        }
        for (i in 0 until whites - 1) {
            val bpc = BLACK_AFTER[i % 7] ?: continue
            val key = (i / 7) * 12 + bpc
            fill.color = if (key in lit) TEAL else INK
            val bw = ww * 0.62f
            val bx = x + (i + 1) * ww - bw / 2
            c.drawRect(RectF(bx, top, bx + bw, top + kh * 0.62f), fill)
        }
    }

    // ------------------------------------------------------------ pages
    private fun paginate(bl: List<Block>): List<List<Pair<Float, Block>>> {
        val pages = ArrayList<List<Pair<Float, Block>>>()
        var cur = ArrayList<Pair<Float, Block>>()
        var y = M
        for (b in bl) {
            if (cur.isNotEmpty() && y + b.h > PAGE_H - M - TOP_ROOM) { pages.add(cur); cur = ArrayList(); y = M }
            cur.add(y to b); y += b.h
        }
        if (cur.isNotEmpty()) pages.add(cur)
        return pages
    }

    private fun drawPage(c: Canvas, page: List<Pair<Float, Block>>, title: String, n: Int, total: Int) {
        c.drawColor(Color.WHITE)
        page.forEach { (y, b) -> b.draw(c, y) }
        val foot = if (total > 1) "${fit(title, pSmall, CW - 120f)}  ·  page $n / $total" else ""
        if (foot.isNotEmpty()) c.drawText(foot, M, PAGE_H - M + 6f, pSmall)
        c.drawText("Chord Reader", PAGE_W - M - pSmall.measureText("Chord Reader"), PAGE_H - M + 6f, pSmall)
    }

    // ------------------------------------------------------------ files
    private fun outDir(ctx: Context) = File(ctx.cacheDir, "exports").apply { deleteRecursively(); mkdirs() }

    private fun safeName(t: String) = t.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").trim().take(60).ifEmpty { "song" }

    fun pdf(ctx: Context, song: ExportSong, pics: Boolean, instrument: String): List<File> {
        val pages = paginate(blocks(song, pics, instrument))
        val doc = PdfDocument()
        pages.forEachIndexed { i, p ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W.toInt(), PAGE_H.toInt(), i + 1).create())
            drawPage(page.canvas, p, song.title, i + 1, pages.size)
            doc.finishPage(page)
        }
        val f = File(outDir(ctx), safeName(song.title) + ".pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return listOf(f)
    }

    /** One PNG per page (2x sharper than the PDF points). */
    fun png(ctx: Context, song: ExportSong, pics: Boolean, instrument: String): List<File> {
        val pages = paginate(blocks(song, pics, instrument))
        val dir = outDir(ctx)
        val name = safeName(song.title)
        return pages.mapIndexed { i, p ->
            val bmp = Bitmap.createBitmap((PAGE_W * 2).toInt(), (PAGE_H * 2).toInt(), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.scale(2f, 2f)
            drawPage(c, p, song.title, i + 1, pages.size)
            val f = File(dir, if (pages.size == 1) "$name.png" else "$name - page ${i + 1}.png")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            f
        }
    }

    fun docx(ctx: Context, song: ExportSong, pics: Boolean, instrument: String): List<File> {
        var png: ByteArray? = null
        var hPt = 0f
        if (pics) {
            val pb = pictureBlocks(song, instrument)
            hPt = pb.sumOf { it.h.toDouble() }.toFloat()
            if (hPt > 0f) {
                val bmp = Bitmap.createBitmap((CW * 2).toInt(), (hPt * 2).toInt(), Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                c.drawColor(Color.WHITE)
                c.scale(2f, 2f)
                c.translate(-M, 0f)                       // blocks draw from x = M
                var y = 0f
                pb.forEach { it.draw(c, y); y += it.h }
                png = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                bmp.recycle()
            }
        }
        val f = File(outDir(ctx), safeName(song.title) + ".docx")
        DocxWriter.write(song, png, CW, hPt, f)
        return listOf(f)
    }

    /** Open the phone's Share menu (save to Files, LINE, Drive, ...). */
    fun share(ctx: Context, files: List<File>, mime: String) {
        val auth = ctx.packageName + ".files"
        val uris = files.map { FileProvider.getUriForFile(ctx, auth, it) }
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        send.type = mime
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(files[0].name, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        ctx.startActivity(Intent.createChooser(send, "Save or send").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
