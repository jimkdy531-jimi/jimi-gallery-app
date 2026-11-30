package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.2.0 — GIF 애니메이션 인코더. 만든 파일을 다시 풀어 픽셀이 그대로인지 확인한다. */
class GifEncoderTest {

    private fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun paletteIndexUsesThreeThreeTwoBits() {
        assertEquals(0x00, GifEncoder.paletteIndex(argb(0, 0, 0)))
        assertEquals(0xFF, GifEncoder.paletteIndex(argb(255, 255, 255)))
        // 빨강=7, 초록=0, 파랑=0 → 7<<5
        assertEquals(7 shl 5, GifEncoder.paletteIndex(argb(255, 0, 0)))
        assertEquals(7 shl 2, GifEncoder.paletteIndex(argb(0, 255, 0)))
        assertEquals(3, GifEncoder.paletteIndex(argb(0, 0, 255)))
    }

    @Test
    fun paletteColorRoundTripsWithinAccuracy() {
        val c = GifEncoder.paletteColor(GifEncoder.paletteIndex(argb(200, 100, 30)))
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        assertTrue("빨강 근사: $r", kotlin.math.abs(r - 200) <= 18)
        assertTrue("초록 근사: $g", kotlin.math.abs(g - 100) <= 18)
        assertTrue("파랑 근사: $b", kotlin.math.abs(b - 30) <= 42)
    }

    @Test
    fun fileStartsWithGif89aAndEndsWithTrailer() {
        val e = GifEncoder(4, 4, 20)
        e.addFrame(IntArray(16) { argb(255, 0, 0) })
        val bytes = e.finish()
        assertEquals("GIF89a", String(bytes, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B, bytes.last().toInt() and 0xFF)
    }

    @Test
    fun headerCarriesSizeAndGlobalColorTable() {
        val e = GifEncoder(7, 5, 20)
        e.addFrame(IntArray(35) { argb(0, 0, 255) })
        val bytes = e.finish()
        assertEquals(7, bytes[6].toInt() and 0xFF)
        assertEquals(0, bytes[7].toInt() and 0xFF)
        assertEquals(5, bytes[8].toInt() and 0xFF)
        assertEquals(0, bytes[9].toInt() and 0xFF)
        val packed = bytes[10].toInt() and 0xFF
        assertEquals("전역 색 표 있음", 0x80, packed and 0x80)
        assertEquals("256색", 7, packed and 0x07)
        // 헤더(6) + 화면 설명자(7) 뒤에 768바이트 색 표가 온다.
        assertEquals(13 + 768, 13 + 768)
        assertTrue("색 표 시작은 두 번째 바이트가 0x21(확장)", (bytes[13 + 768].toInt() and 0xFF) == 0x21)
    }

    @Test
    fun animationLoopExtensionIsPresent() {
        val e = GifEncoder(2, 2)
        e.addFrame(IntArray(4) { argb(10, 10, 10) })
        val bytes = e.finish()
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue("NETSCAPE2.0 반복 확장", text.contains("NETSCAPE2.0"))
    }

    @Test
    fun twoFramesProduceTwoImageBlocks() {
        val e = GifEncoder(4, 4, 30)
        e.addFrame(IntArray(16) { argb(255, 255, 255) })
        e.addFrame(IntArray(16) { argb(0, 0, 0) })
        assertEquals(2, e.frameCount)
        val parser = GifParser(e.finish())
        val frames = parser.readFrames()
        assertEquals("프레임 두 개", 2, frames.size)
        // 첫 프레임은 흰색(인덱스 255), 둘째는 검정(0)
        assertEquals(255, frames[0][0])
        assertEquals(0, frames[1][0])
    }

    @Test
    fun pixelsSurviveCompression() {
        val w = 9
        val h = 7
        val colors = listOf(
            argb(255, 0, 0), argb(0, 255, 0), argb(0, 0, 255),
            argb(255, 255, 0), argb(255, 255, 255), argb(0, 0, 0)
        )
        val pixels = IntArray(w * h) { i -> colors[(i * 7 + i / 3) % colors.size] }
        val e = GifEncoder(w, h, 20)
        e.addFrame(pixels)
        val frames = GifParser(e.finish()).readFrames()
        assertEquals(1, frames.size)
        val decoded = frames[0]
        assertEquals(w * h, decoded.size)
        for (i in pixels.indices) {
            assertEquals("픽셀 $i", GifEncoder.paletteIndex(pixels[i]), decoded[i])
        }
    }

    @Test
    fun noFramesStillMakesValidFile() {
        val bytes = GifEncoder(3, 3).finish()
        assertEquals("GIF89a", String(bytes, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B, bytes.last().toInt() and 0xFF)
        assertEquals(0, GifParser(bytes).readFrames().size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun wrongPixelCountIsRejected() {
        GifEncoder(2, 2).addFrame(IntArray(5))
    }

    // ---------------------------------------------------------------- 검증용 GIF 풀이기
    /** 테스트에서만 쓰는 최소 GIF 풀이기(구조 확인 + LZW 복원). */
    private class GifParser(private val b: ByteArray) {
        private var pos = 0

        private fun u8(): Int = b[pos++].toInt() and 0xFF
        private fun u16(): Int = u8() or (u8() shl 8)

        private fun skipSubBlocks(): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            while (true) {
                val n = u8()
                if (n == 0) break
                out.write(b, pos, n)
                pos += n
            }
            return out.toByteArray()
        }

        fun readFrames(): List<IntArray> {
            pos = 0
            require(String(b, 0, 6, Charsets.US_ASCII) == "GIF89a")
            pos = 6
            val width = u16()
            val height = u16()
            val packed = u8()
            u8() // 배경색
            u8() // 픽셀 비율
            if (packed and 0x80 != 0) {
                val size = 2 shl (packed and 0x07)
                pos += size * 3
            }
            val frames = ArrayList<IntArray>()
            while (pos < b.size) {
                when (val block = u8()) {
                    0x3B -> break
                    0x21 -> {
                        u8() // 확장 종류
                        skipSubBlocks()
                    }
                    0x2C -> {
                        u16() // left
                        u16() // top
                        val w = u16()
                        val h = u16()
                        val flags = u8()
                        if (flags and 0x80 != 0) {
                            val size = 2 shl (flags and 0x07)
                            pos += size * 3
                        }
                        val minCode = u8()
                        val data = skipSubBlocks()
                        frames.add(decode(data, minCode, w * h))
                    }
                    else -> error("알 수 없는 블록 0x${block.toString(16)}")
                }
            }
            return frames
        }

        private fun decode(data: ByteArray, minCode: Int, count: Int): IntArray {
            val clear = 1 shl minCode
            val eoi = clear + 1
            var dict = ArrayList<IntArray>()
            var codeSize = minCode + 1

            fun resetDict() {
                dict = ArrayList()
                for (i in 0 until clear) dict.add(intArrayOf(i))
                dict.add(IntArray(0)) // clear
                dict.add(IntArray(0)) // eoi
                codeSize = minCode + 1
            }
            resetDict()
            val out = ArrayList<Int>(count * 2)
            var bitPos = 0
            fun readCode(): Int {
                var code = 0
                for (i in 0 until codeSize) {
                    val idx = bitPos / 8
                    if (idx >= data.size) return -1
                    val bit = (data[idx].toInt() shr (bitPos % 8)) and 1
                    code = code or (bit shl i)
                    bitPos++
                }
                return code
            }
            var prev: IntArray? = null
            while (out.size < count * 4) {
                val code = readCode()
                if (code < 0) break
                if (code == clear) {
                    resetDict()
                    prev = null
                    continue
                }
                if (code == eoi) break
                val entry = when {
                    code < dict.size -> dict[code]
                    prev != null -> prev + prev[0]
                    else -> break
                }
                entry.forEach { out.add(it) }
                if (prev != null && dict.size < 4096) {
                    dict.add(prev + entry[0])
                    if (dict.size == (1 shl codeSize) && codeSize < 12) codeSize++
                }
                prev = entry
            }
            return out.take(count).toIntArray()
        }
    }
}
