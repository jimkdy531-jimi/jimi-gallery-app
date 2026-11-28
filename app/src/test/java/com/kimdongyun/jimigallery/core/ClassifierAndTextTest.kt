package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassifierAndTextTest {

    private fun photo(name: String, bucket: String = "Camera", rel: String = "DCIM/Camera/", size: Long = 1_000_000) =
        PhotoInfo(
            id = 1, uriString = "content://media/external/images/media/1", name = name, mime = "image/jpeg",
            takenAt = 1_766_000_000_000, modifiedAt = 0, size = size, width = 4000, height = 3000,
            bucket = bucket, relPath = rel
        )

    @Test
    fun classifiesByFileNameAndFolder() {
        assertEquals("스크린샷", CategoryClassifier.classify(photo("Screenshot_20261120-0912.png", "Screenshots", "DCIM/Screenshots/")))
        assertEquals("영수증·계약서", CategoryClassifier.classify(photo("2026_세방빌딩_임대차계약서.jpg")))
        assertEquals("부동산·토지", CategoryClassifier.classify(photo("퇴촌_땅_전경.jpg")))
        assertEquals("세방·업무", CategoryClassifier.classify(photo("만리동_4층_전기료.jpg")))
        assertEquals("차량·버스", CategoryClassifier.classify(photo("N75_계기판.jpg")))
        assertEquals("가족", CategoryClassifier.classify(photo("지효_생일_케이크.jpg")))
        assertEquals("일상", CategoryClassifier.classify(photo("20261120_120000.jpg")))
    }

    @Test
    fun fallsBackWhenCategoryListChanged() {
        val cats = listOf("가족", "기타")
        val out = CategoryClassifier.classify(photo("Screenshot_1.png"), categories = cats)
        assertEquals("기타", out)
    }

    @Test
    fun formatsBytes() {
        assertEquals("512 B", TextUtil.formatBytes(512))
        assertEquals("2 KB", TextUtil.formatBytes(2048))
        assertEquals("3.0 MB", TextUtil.formatBytes(3L * 1024 * 1024))
        assertEquals("1.50 GB", TextUtil.formatBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun makesUniqueFileName() {
        assertEquals("a.jpg", TextUtil.uniqueName("a.jpg", emptySet()))
        assertEquals("a (2).jpg", TextUtil.uniqueName("a.jpg", setOf("a.jpg")))
        assertEquals("a (3).jpg", TextUtil.uniqueName("a.jpg", setOf("a.jpg", "a (2).jpg")))
    }

    @Test
    fun sanitizesForbiddenCharacters() {
        val out = TextUtil.sanitizeFileName("IMG/2026:계약*서?.jpg")
        assertEquals(false, out.contains("/"))
        assertEquals(false, out.contains(":"))
        assertEquals(false, out.contains("*"))
        assertEquals(false, out.contains("?"))
    }

    @Test
    fun dayLabelUsesKorean() {
        val label = TextUtil.dayLabel(1_766_000_000_000)
        assertTrue(label.contains("년"))
        assertTrue(label.contains("월"))
    }
}
