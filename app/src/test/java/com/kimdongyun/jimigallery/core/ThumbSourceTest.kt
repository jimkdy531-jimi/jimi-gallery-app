package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException

/** 썸네일 폴백 순서(원래 URI → MediaStore EXTERNAL)와 실패 사유 표기를 검증한다. */
class ThumbSourceTest {

    @Test
    fun primaryUriFirstThenExternalMediaStore() {
        val out = ThumbSource.candidates("content://media/external_primary/images/media/42", 42L)
        assertEquals(
            listOf(
                "content://media/external_primary/images/media/42",
                "content://media/external/images/media/42"
            ),
            out
        )
    }

    @Test
    fun duplicateCandidateIsKeptOnce() {
        val out = ThumbSource.candidates("content://media/external/images/media/7", 7L)
        assertEquals(listOf("content://media/external/images/media/7"), out)
    }

    @Test
    fun blankUriFallsBackToMediaStoreId() {
        assertEquals(
            listOf("content://media/external/images/media/9"),
            ThumbSource.candidates("   ", 9L)
        )
    }

    @Test
    fun noCandidatesWithoutUriOrId() {
        assertTrue(ThumbSource.candidates("", 0L).isEmpty())
    }

    @Test
    fun imageDecoderOnlyFromApi28() {
        assertFalse(ThumbSource.supportsImageDecoder(26))
        assertFalse(ThumbSource.supportsImageDecoder(27))
        assertTrue(ThumbSource.supportsImageDecoder(28))
        assertTrue(ThumbSource.supportsImageDecoder(36))
        assertEquals(28, ThumbSource.IMAGE_DECODER_MIN_SDK)
    }

    @Test
    fun describeKeepsExceptionClassAndMessage() {
        val line = ThumbSource.describe(FileNotFoundException("No entry for content://media/external/images/media/31"))
        assertTrue(line, line.startsWith("FileNotFoundException: "))
        assertTrue(line, line.contains("/media/31"))
    }

    @Test
    fun describeHandlesNullMessage() {
        assertTrue(ThumbSource.describe(RuntimeException()).contains("메시지 없음"))
    }
}
