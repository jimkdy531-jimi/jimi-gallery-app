package com.kimdongyun.jimigallery.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DupAndPlanTest {

    private fun p(
        id: Long,
        name: String = "IMG_$id.jpg",
        size: Long = 3_000_000,
        time: Long = 1_766_000_000_000 + id * 1000,
        w: Int = 4000,
        h: Int = 3000,
        bucket: String = "Camera",
        rel: String = "DCIM/Camera/"
    ) = PhotoInfo(id, "content://media/external/images/media/$id", name, "image/jpeg", time, 0, size, w, h, bucket, rel)

    @Test
    fun findsDuplicatesBySizeAndTime() {
        val photos = listOf(
            p(1, size = 3_000_000, time = 1_700_000_000_000),
            p(2, size = 3_000_000, time = 1_700_000_030_000),
            p(3, size = 8_000_000, time = 1_700_000_060_000),
            p(4, size = 5_000_000, time = 1_700_000_090_000)
        )
        val groups = DupFinder.findDuplicates(photos)
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].photos.size)
        assertEquals(1, groups[0].removable.size)
    }

    @Test
    fun doesNotPairSameSizeButFarApartOrDifferentResolution() {
        val photos = listOf(
            p(1, size = 3_000_000, time = 1_700_000_000_000),
            p(2, size = 3_000_000, time = 1_700_500_000_000),
            p(3, size = 7_000_000, time = 1_700_000_001_000, w = 1000, h = 700),
            p(4, size = 7_000_000, time = 1_700_000_002_000, w = 2000, h = 1500)
        )
        assertEquals(0, DupFinder.findDuplicates(photos).size)
    }

    @Test
    fun findsScreenshotsAndLargePhotos() {
        val photos = listOf(
            p(1, name = "Screenshot_20261120-1010.png", bucket = "Screenshots"),
            p(2, name = "KakaoTalk_20261120.jpg", size = 12L * 1024 * 1024),
            p(3, name = "small.jpg", size = 100_000)
        )
        assertEquals(listOf(1L), DupFinder.findScreenshots(photos).map { it.id })
        assertEquals(listOf(2L), DupFinder.findLarge(photos).map { it.id })
    }

    @Test
    fun groupsByFolderForSummary() {
        val photos = listOf(p(1), p(2), p(3, rel = "Pictures/Screenshots/"))
        val out = DupFinder.byFolder(photos)
        assertEquals(2, out.size)
        assertEquals("DCIM", out[0].first)
        assertEquals(2, out[0].second)
        assertEquals(3_000_000L * 2, out[0].third)
        assertEquals("Pictures", out[1].first)
    }

    @Test
    fun parsesServerPlan() {
        val json = """
            {"ok":true,"plan":{"session_id":"s1","summary":"가족 사진은 가족 폴더로","created_at":"2026-11-28T12:00:00+09:00",
            "items":[
              {"id":"10","folder":"가족","action":"move","note":"생일","drive_backup":true},
              {"id":"11","folder":"스크린샷","action":"delete","note":""},
              {"id":"12","folder":"세방·업무","action":"drive","note":"계약서","drive_backup":true},
              {"id":"13","folder":"","action":"keep","note":"그대로"}
            ]}}
        """.trimIndent()
        val plan = PlanParser.parse(json)
        assertEquals("가족 사진은 가족 폴더로", plan.summary)
        assertEquals(4, plan.items.size)
        assertEquals(1, plan.countAction("move"))
        assertEquals(1, plan.countAction("delete"))
        assertEquals(2, plan.driveTargets().size)
        assertEquals(mapOf("가족" to 1, "세방·업무" to 1), plan.countByFolder())
    }

    @Test
    fun emptyOrBrokenPlanIsSafe() {
        assertEquals(0, PlanParser.parse("{}").items.size)
        assertEquals(0, PlanParser.parse("not json").items.size)
    }

    @Test
    fun plansUploadBatches() {
        val ids = (1..20).map { it.toString() }
        val batches = UploadPlanner.batches(ids, 8)
        assertEquals(3, batches.size)
        assertEquals(8, batches[0].size)
        assertEquals(4, batches[2].size)
        assertTrue(UploadPlanner.batches(emptyList(), 8).isEmpty())
    }

    @Test
    fun picksSampleSizeAndScale() {
        assertEquals(1, UploadPlanner.thumbSampleSize(640, 480))
        assertEquals(2, UploadPlanner.thumbSampleSize(1280, 960))
        assertEquals(4, UploadPlanner.thumbSampleSize(4000, 3000))
        assertEquals(320 to 240, UploadPlanner.scaledSize(4000, 3000, 320))
        assertEquals(640 to 480, UploadPlanner.scaledSize(4000, 3000))
        assertEquals(480 to 640, UploadPlanner.scaledSize(3000, 4000))
    }
}
