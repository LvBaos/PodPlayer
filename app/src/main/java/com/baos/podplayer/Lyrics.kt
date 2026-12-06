package com.baos.podplayer

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Lyrics of one track. [times] (ms, same length as [lines]) is null for unsynced lyrics. */
class Lyrics(val lines: List<String>, val times: LongArray?) {
    /** Index of the line being sung at [posMs] (-1 before the first line). */
    fun activeIndex(posMs: Long): Int {
        val t = times ?: return -1
        var idx = -1
        for (i in t.indices) {
            if (t[i] <= posMs) idx = i else break
        }
        return idx
    }
}

/** Reads lyrics embedded in the audio file itself: MP3 (ID3 USLT/SYLT), FLAC (Vorbis comment), M4A (lyr atom). */
object LyricsReader {
    fun read(ctx: Context, uri: Uri): Lyrics? = try {
        readInternal(ctx, uri)
    } catch (e: Exception) {
        null
    }

    private fun readInternal(ctx: Context, uri: Uri): Lyrics? {
        var kind = 0 // 1 = mp3/id3, 2 = flac, 3 = m4a
        var result: Lyrics? = null
        ctx.contentResolver.openInputStream(uri)?.use { raw ->
            val ins = BufferedInputStream(raw, 16)
            ins.mark(16)
            val head = ins.readExact(12) ?: return null
            ins.reset()
            val s4 = String(head, 0, 4, Charsets.ISO_8859_1)
            when {
                s4.startsWith("ID3") -> {
                    kind = 1
                    result = parseId3(ins)
                }
                s4 == "fLaC" -> {
                    kind = 2
                    result = parseFlac(ins)
                }
                String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> kind = 3
            }
        }
        if (kind == 3) {
            ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                result = parseM4a(FileInputStream(pfd.fileDescriptor).channel)
            }
        }
        return result
    }

    // ------------------------------------------------------------- ID3v2

    private fun parseId3(ins: InputStream): Lyrics? {
        val h = ins.readExact(10) ?: return null
        val major = h[3].toInt()
        if (major < 2 || major > 4) return null
        val flags = h[5].toInt() and 0xFF
        val tagUnsync = (flags and 0x80) != 0
        if (tagUnsync && major != 4) return null // whole-tag unsynchronisation (v2.2/v2.3) is not supported
        var remaining = syncsafe(h, 6).toLong()
        if (major >= 3 && (flags and 0x40) != 0) { // extended header
            val eh = ins.readExact(4) ?: return null
            val skip = if (major == 4) syncsafe(eh, 0) - 4 else be32(eh, 0)
            if (skip < 0 || !ins.skipExact(skip.toLong())) return null
            remaining -= (skip + 4)
        }
        val hdrLen = if (major == 2) 6 else 10
        val idLen = if (major == 2) 3 else 4
        var synced: List<Pair<Long, String>>? = null
        var plain: String? = null
        while (remaining >= hdrLen) {
            val fh = ins.readExact(hdrLen) ?: break
            remaining -= hdrLen
            if (fh[0].toInt() == 0) break // padding
            val id = String(fh, 0, idLen, Charsets.ISO_8859_1)
            val size = when (major) {
                2 -> ((fh[3].toInt() and 0xFF) shl 16) or ((fh[4].toInt() and 0xFF) shl 8) or (fh[5].toInt() and 0xFF)
                4 -> syncsafe(fh, 4)
                else -> be32(fh, 4)
            }
            if (size < 0 || size > remaining) break
            val f2 = if (major >= 3) fh[9].toInt() and 0xFF else 0
            val wanted = id == "USLT" || id == "SYLT" || id == "ULT" || id == "SLT"
            if (!wanted || size > 4_000_000) {
                if (!ins.skipExact(size.toLong())) break
                remaining -= size
                continue
            }
            var body = ins.readExact(size) ?: break
            remaining -= size
            if (major == 3 && (f2 and 0xC0) != 0) continue // compressed / encrypted
            if (major == 4 && (f2 and 0x0C) != 0) continue
            if (major == 4 && (f2 and 0x01) != 0 && body.size > 4) body = body.copyOfRange(4, body.size)
            if (major == 4 && ((f2 and 0x02) != 0 || tagUnsync)) body = unsync(body)
            if (id == "USLT" || id == "ULT") {
                if (plain == null) plain = parseUslt(body)
            } else {
                if (synced == null) synced = parseSylt(body)
            }
            if (synced != null) break
        }
        val s = synced
        if (s != null && s.isNotEmpty()) return fromSynced(s)
        val p = plain
        if (p != null) {
            val lrc = parseLrc(p)
            if (lrc != null) return fromSynced(lrc)
            return Lyrics(p.split('\n').map { it.trimEnd('\r') }, null)
        }
        return null
    }

    private fun parseUslt(b: ByteArray): String? {
        if (b.size < 5) return null
        val enc = b[0].toInt() and 0xFF
        val i = skipTerminated(b, 4, enc) // enc + 3 language bytes, then the content descriptor
        if (i >= b.size) return null
        val text = decode(b, i, b.size - i, enc).trimEnd('\u0000').trim()
        return if (text.isEmpty()) null else text
    }

    private fun parseSylt(b: ByteArray): List<Pair<Long, String>>? {
        if (b.size < 7) return null
        val enc = b[0].toInt() and 0xFF
        val format = b[4].toInt() and 0xFF // 1 = MPEG frames, 2 = milliseconds
        var i = skipTerminated(b, 6, enc)
        val term = if (enc == 1 || enc == 2) 2 else 1
        val out = ArrayList<Pair<Long, String>>()
        while (i < b.size) {
            var j = i
            if (term == 1) {
                while (j < b.size && b[j].toInt() != 0) j++
            } else {
                while (j + 1 < b.size && !(b[j].toInt() == 0 && b[j + 1].toInt() == 0)) j += 2
            }
            if (j >= b.size) break
            val text = decode(b, i, j - i, enc).trim('\n', '\r', '\u0000')
            i = j + term
            if (i + 4 > b.size) break
            val t = ((b[i].toLong() and 0xFF) shl 24) or ((b[i + 1].toLong() and 0xFF) shl 16) or
                ((b[i + 2].toLong() and 0xFF) shl 8) or (b[i + 3].toLong() and 0xFF)
            i += 4
            val ms = if (format == 1) (t * 26.122).toLong() else t
            if (text.isNotEmpty()) out += ms to text
        }
        if (out.isEmpty()) return null
        out.sortBy { it.first }
        return out
    }

    // ------------------------------------------------------------- FLAC

    private fun parseFlac(ins: InputStream): Lyrics? {
        val sig = ins.readExact(4) ?: return null
        if (String(sig, Charsets.ISO_8859_1) != "fLaC") return null
        while (true) {
            val h = ins.readExact(4) ?: return null
            val last = (h[0].toInt() and 0x80) != 0
            val type = h[0].toInt() and 0x7F
            val len = ((h[1].toInt() and 0xFF) shl 16) or ((h[2].toInt() and 0xFF) shl 8) or (h[3].toInt() and 0xFF)
            if (type == 4 && len < 8_000_000) {
                val b = ins.readExact(len) ?: return null
                return vorbisLyrics(b)
            }
            if (!ins.skipExact(len.toLong())) return null
            if (last) return null
        }
    }

    private fun vorbisLyrics(b: ByteArray): Lyrics? {
        var p = 0
        val vendor = le32(b, p)
        p += 4 + vendor
        val n = le32(b, p)
        p += 4
        for (k in 0 until n) {
            if (p + 4 > b.size) break
            val l = le32(b, p)
            p += 4
            if (l < 0 || p + l > b.size) break
            val s = String(b, p, l, Charsets.UTF_8)
            p += l
            val eq = s.indexOf('=')
            if (eq <= 0) continue
            val key = s.substring(0, eq).uppercase()
            if (key == "LYRICS" || key == "UNSYNCEDLYRICS" || key == "SYNCEDLYRICS") {
                val v = s.substring(eq + 1)
                val lrc = parseLrc(v)
                if (lrc != null) return fromSynced(lrc)
                if (v.isNotBlank()) return Lyrics(v.split('\n').map { it.trimEnd('\r') }, null)
            }
        }
        return null
    }

    // ------------------------------------------------------------- M4A / MP4

    private fun parseM4a(ch: FileChannel): Lyrics? {
        val size = ch.size()
        var pos = 0L
        while (pos + 8 <= size) {
            val hdr = ByteBuffer.allocate(16)
            ch.position(pos)
            ch.read(hdr)
            hdr.flip()
            if (hdr.remaining() < 8) return null
            var atom = hdr.getInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4)
            hdr.get(type)
            val name = String(type, Charsets.ISO_8859_1)
            if (atom == 1L && hdr.remaining() >= 8) atom = hdr.getLong()
            if (atom == 0L) atom = size - pos
            if (atom < 8) return null
            if (name == "moov") {
                val len = minOf(atom, 16_000_000L).toInt()
                val buf = ByteBuffer.allocate(len)
                ch.position(pos)
                while (buf.hasRemaining()) {
                    if (ch.read(buf) < 0) break
                }
                return lyrFromMoov(buf.array())
            }
            pos += atom
        }
        return null
    }

    private fun lyrFromMoov(b: ByteArray): Lyrics? {
        // atom "(c)lyr" = A9 6C 79 72, followed later by a "data" atom: size(4) "data"(4) flags(8) text
        var i = 0
        while (i + 4 < b.size) {
            if ((b[i].toInt() and 0xFF) == 0xA9 && b[i + 1] == 'l'.code.toByte() &&
                b[i + 2] == 'y'.code.toByte() && b[i + 3] == 'r'.code.toByte()
            ) {
                val d = i + 4
                if (d + 16 <= b.size && String(b, d + 4, 4, Charsets.ISO_8859_1) == "data") {
                    val sz = be32(b, d)
                    val end = minOf(d + sz, b.size)
                    if (end > d + 16) {
                        val text = String(b, d + 16, end - d - 16, Charsets.UTF_8).trim()
                        val lrc = parseLrc(text)
                        if (lrc != null) return fromSynced(lrc)
                        if (text.isNotEmpty()) return Lyrics(text.split('\n').map { it.trimEnd('\r') }, null)
                    }
                }
                return null
            }
            i++
        }
        return null
    }

    // ------------------------------------------------------------- LRC text ("[01:23.45] line")

    fun parseLrc(text: String): List<Pair<Long, String>>? {
        val re = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        val out = ArrayList<Pair<Long, String>>()
        for (line in text.lines()) {
            val ms = re.findAll(line).toList()
            if (ms.isEmpty()) continue
            val lyric = line.substring(ms.last().range.last + 1).trim()
            for (m in ms) {
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val fr = if (frac.isEmpty()) 0L else frac.padEnd(3, '0').take(3).toLong()
                out += (min * 60_000L + sec * 1000L + fr) to lyric
            }
        }
        if (out.size < 3) return null
        out.sortBy { it.first }
        return out
    }

    private fun fromSynced(l: List<Pair<Long, String>>): Lyrics =
        Lyrics(l.map { it.second }, LongArray(l.size) { l[it].first })

    // ------------------------------------------------------------- helpers

    private fun syncsafe(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0x7F) shl 21) or ((b[o + 1].toInt() and 0x7F) shl 14) or
            ((b[o + 2].toInt() and 0x7F) shl 7) or (b[o + 3].toInt() and 0x7F)

    private fun be32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

    private fun le32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    /** Removes the 0x00 inserted after every 0xFF by ID3 unsynchronisation. */
    private fun unsync(b: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            out.write(b[i].toInt())
            if ((b[i].toInt() and 0xFF) == 0xFF && i + 1 < b.size && b[i + 1].toInt() == 0) i++
            i++
        }
        return out.toByteArray()
    }

    /** Index just after the terminator of a text string starting at [from] (1 byte for ISO/UTF-8, 2 for UTF-16). */
    private fun skipTerminated(b: ByteArray, from: Int, enc: Int): Int {
        if (enc == 1 || enc == 2) {
            var j = from
            while (j + 1 < b.size) {
                if (b[j].toInt() == 0 && b[j + 1].toInt() == 0) return j + 2
                j += 2
            }
            return b.size
        }
        var j = from
        while (j < b.size) {
            if (b[j].toInt() == 0) return j + 1
            j++
        }
        return b.size
    }

    private fun decode(b: ByteArray, off: Int, len: Int, enc: Int): String {
        if (len <= 0) return ""
        return when (enc) {
            1 -> String(b, off, len, Charsets.UTF_16)
            2 -> String(b, off, len, Charsets.UTF_16BE)
            3 -> String(b, off, len, Charsets.UTF_8)
            else -> {
                // "ISO-8859-1" tags are very often really UTF-8 (Vietnamese!): prefer UTF-8 when the bytes are valid
                val strict = strictUtf8(b, off, len)
                strict ?: String(b, off, len, Charsets.ISO_8859_1)
            }
        }
    }

    private fun strictUtf8(b: ByteArray, off: Int, len: Int): String? = try {
        val dec = Charset.forName("UTF-8").newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        dec.decode(ByteBuffer.wrap(b, off, len)).toString()
    } catch (e: CharacterCodingException) {
        null
    }

    private fun InputStream.readExact(n: Int): ByteArray? {
        if (n < 0) return null
        val b = ByteArray(n)
        var o = 0
        while (o < n) {
            val r = read(b, o, n - o)
            if (r < 0) return null
            o += r
        }
        return b
    }

    private fun InputStream.skipExact(n: Long): Boolean {
        var left = n
        while (left > 0) {
            val s = skip(left)
            if (s > 0) {
                left -= s
            } else {
                if (read() < 0) return false
                left--
            }
        }
        return true
    }
}
