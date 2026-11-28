package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniJsonTest {

    @Test
    fun parsesObjectWithKoreanAndNumbers() {
        val o = MiniJson.obj("""{"ok":true,"n":42,"f":1.5,"name":"지효 사진","list":[1,2,3],"nested":{"a":null}}""")!!
        assertEquals(true, o["ok"])
        assertEquals(42L, o["n"])
        assertEquals(1.5, o["f"])
        assertEquals("지효 사진", o["name"])
        assertEquals(listOf(1L, 2L, 3L), o["list"])
        assertEquals(null, (o["nested"] as Map<*, *>)["a"])
    }

    @Test
    fun handlesEscapesAndUnicodeEscape() {
        val o = MiniJson.obj("""{"s":"줄바꿈\n따옴표\"역슬래시\\","u":"\u0041\uD55C"}""")!!
        assertEquals("줄바꿈\n따옴표\"역슬래시\\", o["s"])
        assertEquals("A한", o["u"])
    }

    @Test
    fun writesAndReparses() {
        val src = mapOf(
            "name" to "IMG_20261120_세방 \"계약서\".jpg",
            "size" to 123456L,
            "tags" to listOf("가족", "드라이브"),
            "ok" to true
        )
        val text = MiniJson.write(src)
        val back = MiniJson.obj(text)!!
        assertEquals(src["name"], back["name"])
        assertEquals(123456L, back["size"])
        assertEquals(listOf("가족", "드라이브"), back["tags"])
        assertEquals(true, back["ok"])
    }

    @Test
    fun throwsOnBrokenJson() {
        var threw = false
        try {
            MiniJson.parse("""{"a":1""")
        } catch (e: MiniJson.JsonError) {
            threw = true
        }
        assertTrue(threw)
    }
}
