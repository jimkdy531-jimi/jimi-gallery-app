package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v2.1.0 — 앨범 카드에서 연도를 앞으로 빼는 규칙 검증. */
class AlbumTitleTest {

    @Test
    fun yearAtTheEndMovesToFront() {
        val t = AlbumTitle.parse("가족·생활 2016-2017")
        assertEquals("2016-2017", t.year)
        assertEquals("가족·생활", t.name)
        assertEquals("2016-2017 · 가족·생활", t.display)
    }

    @Test
    fun leadingNumberIsKeptWithTheName() {
        val t = AlbumTitle.parse("05 가족·생활 2016-2017")
        assertEquals("2016-2017", t.year)
        assertEquals("05 가족·생활", t.name)
    }

    @Test
    fun yearAtTheFrontStaysAndNameIsClean() {
        val t = AlbumTitle.parse("2025 가족·생활")
        assertEquals("2025", t.year)
        assertEquals("가족·생활", t.name)
    }

    @Test
    fun tildeAndKoreanYearSuffixAreUnderstood() {
        assertEquals("2019-2026", AlbumTitle.parse("부동산·토지 2019~2026").year)
        assertEquals("2016-2017", AlbumTitle.parse("가족·생활 2016년 – 2017년").year)
        assertEquals("여행", AlbumTitle.parse("여행 2025년").name)
    }

    @Test
    fun namesWithoutYearAreUntouched() {
        val t = AlbumTitle.parse("카메라")
        assertNull(t.year)
        assertEquals("카메라", t.name)
        assertEquals("카메라", t.display)
    }

    @Test
    fun digitsThatAreNotYearsAreNotTaken() {
        val t = AlbumTitle.parse("영수증 1234 5678")
        assertNull(t.year)
        assertEquals("영수증 1234 5678", t.name)
    }

    @Test
    fun onlyAYearStillReadsWell() {
        val t = AlbumTitle.parse("2024")
        assertEquals("2024", t.year)
        assertEquals("", t.name)
        assertEquals("2024", t.display)
    }

    @Test
    fun twoSeparateYearsBecomeOneLabel() {
        val t = AlbumTitle.parse("가족 2016 · 가족 2025")
        assertEquals("2016·2025", t.year)
        assertEquals("가족 가족", t.name)
    }

    @Test
    fun emptyNameIsSafe() {
        val t = AlbumTitle.parse("   ")
        assertNull(t.year)
        assertEquals("", t.display)
    }
}
