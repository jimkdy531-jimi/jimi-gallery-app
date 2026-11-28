package com.kimdongyun.jimigallery

import com.kimdongyun.jimigallery.core.PhotoInfo
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 썸네일 생성이 '조용한 null' 로 끝나지 않는지 확인한다.
 * (v1.0.1 의 0장 업로드 버그: 실패가 전부 삼켜져 원인을 알 수 없었다)
 *
 * Robolectric 은 실제 이미지 디코더를 대신하므로 여기서는 성공/실패 자체가 아니라
 * "실패했다면 반드시 이유가 남는다"는 규칙과, 읽을 수 없는 사진에서도 예외가 밖으로
 * 새지 않는지를 본다. 실패 사유 문구·폴백 순서는 core 단위 테스트(ThumbAttemptTest,
 * ThumbSourceTest)에서 검증한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThumbnailBuilderErrorTest {

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 썸네일 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
    }

    private fun photo(id: Long, name: String, mime: String) = PhotoInfo(
        id = id,
        uriString = "content://media/external/images/media/$id",
        name = name,
        mime = mime,
        takenAt = 0L,
        modifiedAt = 1_700_000_000_000L,
        size = 2_000_000L,
        width = 4000,
        height = 3000,
        bucket = "Camera",
        relPath = "DCIM/Camera/"
    )

    @Test
    fun failureNeverComesBackSilent() {
        val ctx = RuntimeEnvironment.getApplication()
        val p = photo(987_654_321L, "IMG_20261128_150800.heic", "image/heic")

        val result = ThumbnailBuilder.buildWithError(ctx, p)

        if (result.item == null) {
            val error = result.error
            assertNotNull("실패하면 반드시 이유를 남겨야 합니다", error)
            assertTrue("사진 이름이 사유에 있어야 합니다: $error", error!!.contains(p.name))
            assertTrue("MIME 이 사유에 있어야 합니다: $error", error.contains(p.mime))
        } else {
            assertNull("성공이면 실패 사유가 없어야 합니다", result.error)
            assertTrue("썸네일 바이트가 있어야 합니다", result.item!!.thumbBytes > 0)
        }
    }

    @Test
    fun oldBuildApiStillReturnsValueWithoutThrowing() {
        val ctx = RuntimeEnvironment.getApplication()
        val p = photo(987_654_322L, "broken.jpg", "image/jpeg")
        // 예외를 밖으로 던지지 않아야 한다(서비스 스레드가 통째로 죽지 않게).
        ThumbnailBuilder.build(ctx, p)
    }
}
