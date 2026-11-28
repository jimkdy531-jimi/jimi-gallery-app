package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** EXIF 값 표시 형식 검증(정보 시트에 그대로 쓰인다). */
class ExifTextTest {

    @Test
    fun apertureFormatting() {
        assertEquals("f/1.8", ExifText.aperture("1.8"))
        assertEquals("f/2.0", ExifText.aperture("f/2"))
        assertEquals("f/2.8", ExifText.aperture("28/10"))
        assertNull(ExifText.aperture(null))
        assertNull(ExifText.aperture("0/0"))
        assertNull(ExifText.aperture("0"))
    }

    @Test
    fun exposureFormatting() {
        assertEquals("1/125초", ExifText.exposure("0.008"))
        assertEquals("1/125초", ExifText.exposure("1/125"))
        assertEquals("2초", ExifText.exposure("2"))
        assertEquals("1/60초", ExifText.exposure("1/60"))
        assertNull(ExifText.exposure("0"))
        assertNull(ExifText.exposure(null))
    }

    @Test
    fun isoFocalAndCamera() {
        assertEquals("ISO 100", ExifText.iso("100"))
        assertNull(ExifText.iso("0"))
        assertEquals("4.6 mm", ExifText.focalLength("4.6"))
        assertEquals("50 mm", ExifText.focalLength("50/1"))
        assertEquals("Samsung SM-S921N", ExifText.camera("Samsung", "SM-S921N"))
        assertEquals("Samsung SM-S921N", ExifText.camera("Samsung", "Samsung SM-S921N"))
        assertNull(ExifText.camera("", ""))
    }

    @Test
    fun gpsAndResolution() {
        assertEquals("37.649700, 126.886600", ExifText.gps(37.6497, 126.8866))
        assertNull(ExifText.gps(0.0, 0.0))
        assertEquals("4032 × 3024 (12.19 MP)", ExifText.resolution(4032, 3024))
        assertEquals("640 × 480", ExifText.resolution(640, 480))
        assertNull(ExifText.resolution(0, 0))
        assertEquals(37.6497, ExifText.dmsToDecimal(37.0, 38.0, 58.9, false), 0.01)
        assertTrue(ExifText.dmsToDecimal(37.0, 38.0, 58.9, true) < 0)
    }

    @Test
    fun durationAndTrimZero() {
        assertEquals("1:05", ExifText.duration(65_000))
        assertEquals("1:01:05", ExifText.duration(3_665_000))
        assertNull(ExifText.duration(0))
        assertEquals("12", ExifText.trimZero(12.0))
        assertEquals("12.5", ExifText.trimZero(12.50))
    }
}
