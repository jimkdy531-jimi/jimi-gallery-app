package com.kimdongyun.jimigallery.core

import java.io.ByteArrayOutputStream

/**
 * GIF89a 인코더 — v2.2.0 '만들기 → GIF 애니메이션'.
 *
 * 안드로이드 Bitmap 없이 **ARGB 정수 배열**만 받아 GIF 바이트를 만든다(단위 테스트 가능).
 * 색은 3-3-2(빨강 3비트·초록 3비트·파랑 2비트 = 256색) 팔레트로 줄인다.
 * 사진 여러 장을 짧은 애니메이션으로 만들 때 쓰기에 충분하고, 파일도 작다.
 *
 * 형식:
 * `GIF89a` + 화면 설명자 + 전역 색 표 + 반복(NETSCAPE) 확장 + (프레임마다 GCE + 이미지) + `0x3B`
 */
class GifEncoder(
    val width: Int,
    val height: Int,
    /** 프레임 사이 간격(1/100초). 20 = 0.2초. */
    val delayCs: Int = 20
) {

    init {
        require(width in 1..4096) { "width out of range: $width" }
        require(height in 1..4096) { "height out of range: $height" }
    }

    private val out = ByteArrayOutputStream()
    private var frames = 0
    private var finished = false

    /** 한 장을 더한다. [argb] 는 width*height 개의 ARGB 픽셀. */
    fun addFrame(argb: IntArray) {
        require(!finished) { "finish() 뒤에는 프레임을 더할 수 없습니다" }
        require(argb.size == width * height) {
            "픽셀 수가 맞지 않습니다: ${argb.size} != ${width * height}"
        }
        ensureHeader()
        val indices = ByteArray(argb.size)
        for (i in argb.indices) indices[i] = paletteIndex(argb[i]).toByte()

        // Graphic Control Extension — 지연 시간, 투명색 없음.
        out.write(0x21)
        out.write(0xF9)
        out.write(0x04)
        out.write(0x00) // packed: disposal 0, no transparency
        writeShort(delayCs.coerceIn(1, 65535))
        out.write(0x00) // transparent color index
        out.write(0x00) // block terminator

        // Image Descriptor — 전체 화면 한 장.
        out.write(0x2C)
        writeShort(0)
        writeShort(0)
        writeShort(width)
        writeShort(height)
        out.write(0x00) // no local color table, not interlaced

        lzw(indices)
        frames++
    }

    /** GIF 바이트를 마무리해 돌려준다. 프레임이 없어도 형식에 맞는 파일이 나온다. */
    fun finish(): ByteArray {
        if (finished) return out.toByteArray()
        ensureHeader()
        out.write(0x3B)
        finished = true
        return out.toByteArray()
    }

    val frameCount: Int get() = frames

    private fun ensureHeader() {
        if (out.size() > 0) return
        // 헤더 + 화면 설명자
        out.write('G'.code)
        out.write('I'.code)
        out.write('F'.code)
        out.write('8'.code)
        out.write('9'.code)
        out.write('a'.code)
        writeShort(width)
        writeShort(height)
        out.write(0xF7) // 전역 색 표 있음, 8비트 색 해상도, 표 크기 2^8
        out.write(0x00) // 배경 색 인덱스
        out.write(0x00) // 픽셀 비율
        // 전역 색 표(3-3-2)
        for (i in 0 until 256) {
            val r = ((i shr 5) and 0x07) * 255 / 7
            val g = ((i shr 2) and 0x07) * 255 / 7
            val b = (i and 0x03) * 255 / 3
            out.write(r)
            out.write(g)
            out.write(b)
        }
        // NETSCAPE2.0 — 무한 반복
        out.write(0x21)
        out.write(0xFF)
        out.write(0x0B)
        for (ch in "NETSCAPE2.0") out.write(ch.code)
        out.write(0x03)
        out.write(0x01)
        writeShort(0)
        out.write(0x00)
    }

    private fun writeShort(v: Int) {
        out.write(v and 0xFF)
        out.write((v shr 8) and 0xFF)
    }

    /** LZW 압축 — GIF 규격(최소 코드 크기 8, 256색). */
    private fun lzw(indices: ByteArray) {
        out.write(8) // LZW minimum code size
        val writer = BlockWriter(out)
        val bits = BitWriter(writer)
        val dict = HashMap<Int, Int>(4096)
        val clear = 256
        val eoi = 257
        var nextCode = 258
        var codeSize = 9

        bits.write(clear, codeSize)
        if (indices.isEmpty()) {
            bits.write(eoi, codeSize)
            bits.flush()
            writer.finish()
            return
        }
        var prefix = indices[0].toInt() and 0xFF
        for (i in 1 until indices.size) {
            val c = indices[i].toInt() and 0xFF
            val key = (prefix shl 8) or c
            val found = dict[key]
            if (found != null) {
                prefix = found
            } else {
                bits.write(prefix, codeSize)
                if (nextCode < 4096) {
                    dict[key] = nextCode
                    nextCode++
                    if (nextCode > (1 shl codeSize) - 1 && codeSize < 12) codeSize++
                } else {
                    // 표가 꽉 찼다 — 사전을 비우고 다시 시작한다.
                    bits.write(clear, codeSize)
                    dict.clear()
                    nextCode = 258
                    codeSize = 9
                }
                prefix = c
            }
        }
        bits.write(prefix, codeSize)
        bits.write(eoi, codeSize)
        bits.flush()
        writer.finish()
    }

    companion object {
        /** ARGB 색 → 3-3-2 팔레트 인덱스(0~255). */
        fun paletteIndex(argb: Int): Int {
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            return ((r shr 5) shl 5) or ((g shr 5) shl 2) or (b shr 6)
        }

        /** 3-3-2 팔레트 인덱스 → ARGB 색. */
        fun paletteColor(index: Int): Int {
            val r = ((index shr 5) and 0x07) * 255 / 7
            val g = ((index shr 2) and 0x07) * 255 / 7
            val b = (index and 0x03) * 255 / 3
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** 255바이트 블록으로 나눠 쓰는 도우미(GIF 이미지 데이터 형식). */
    private class BlockWriter(private val out: ByteArrayOutputStream) {
        private val buf = ByteArrayOutputStream(256)

        fun write(b: Int) {
            buf.write(b)
            if (buf.size() == 255) flushBlock()
        }

        private fun flushBlock() {
            if (buf.size() == 0) return
            out.write(buf.size())
            out.write(buf.toByteArray())
            buf.reset()
        }

        fun finish() {
            flushBlock()
            out.write(0x00)
        }
    }

    /** LSB 부터 비트를 채워 쓰는 도우미. */
    private class BitWriter(private val out: BlockWriter) {
        private var cur = 0
        private var curBits = 0

        fun write(code: Int, bits: Int) {
            cur = cur or ((code and ((1 shl bits) - 1)) shl curBits)
            curBits += bits
            while (curBits >= 8) {
                out.write(cur and 0xFF)
                cur = cur shr 8
                curBits -= 8
            }
        }

        fun flush() {
            if (curBits > 0) {
                out.write(cur and 0xFF)
                cur = 0
                curBits = 0
            }
        }
    }
}
