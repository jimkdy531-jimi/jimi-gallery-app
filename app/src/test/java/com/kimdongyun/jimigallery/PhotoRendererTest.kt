package com.kimdongyun.jimigallery

import android.graphics.Matrix
import com.kimdongyun.jimigallery.core.CropRect
import com.kimdongyun.jimigallery.core.EditSpec
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v2.1.0 — 편집 값이 사진 좌표에 제대로 옮겨지는지(회전·반전 뒤 모서리 위치).
 * 실제 그리기(Canvas)는 기기에서 확인해야 하지만, 변환 행렬은 여기서 검증한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhotoRendererTest {

    private fun mapPoint(m: Matrix, x: Float, y: Float): Pair<Float, Float> {
        val pts = floatArrayOf(x, y)
        m.mapPoints(pts)
        return pts[0] to pts[1]
    }

    @Test
    fun noEditKeepsTheImageInPlace() {
        val m = PhotoRenderer.orientationMatrix(1200, 800, EditSpec())
        assertEquals(0f, mapPoint(m, 0f, 0f).first, 0.01f)
        assertEquals(0f, mapPoint(m, 0f, 0f).second, 0.01f)
        assertEquals(1200f, mapPoint(m, 1200f, 800f).first, 0.01f)
        assertEquals(800f, mapPoint(m, 1200f, 800f).second, 0.01f)
    }

    @Test
    fun rotate90PutsTopLeftAtTopRight() {
        val m = PhotoRenderer.orientationMatrix(1200, 800, EditSpec(rotation = 90))
        // 시계 방향 90도: 원본 왼쪽 위가 오른쪽 위로.
        val (x, y) = mapPoint(m, 0f, 0f)
        assertEquals(800f, x, 0.01f)
        assertEquals(0f, y, 0.01f)
        // 원본 왼쪽 아래 → 왼쪽 위
        val (x2, y2) = mapPoint(m, 0f, 800f)
        assertEquals(0f, x2, 0.01f)
        assertEquals(0f, y2, 0.01f)
        // 회전 뒤 사진은 800×1200 — 원본 오른쪽 아래는 왼쪽 아래로, 오른쪽 위는 오른쪽 아래로.
        val (x3, y3) = mapPoint(m, 1200f, 800f)
        assertEquals(0f, x3, 0.01f)
        assertEquals(1200f, y3, 0.01f)
        val (x4, y4) = mapPoint(m, 1200f, 0f)
        assertEquals(800f, x4, 0.01f)
        assertEquals(1200f, y4, 0.01f)
    }

    @Test
    fun rotate180FlipsBothWays() {
        val m = PhotoRenderer.orientationMatrix(1200, 800, EditSpec(rotation = 180))
        val (x, y) = mapPoint(m, 0f, 0f)
        assertEquals(1200f, x, 0.01f)
        assertEquals(800f, y, 0.01f)
    }

    @Test
    fun flipMirrorsHorizontally() {
        val m = PhotoRenderer.orientationMatrix(1200, 800, EditSpec(flipH = true))
        val (x, y) = mapPoint(m, 0f, 0f)
        assertEquals(1200f, x, 0.01f)
        assertEquals(0f, y, 0.01f)
    }

    @Test
    fun cropOffsetMovesTheKeptPartToTheOrigin() {
        val spec = EditSpec(crop = CropRect(0.25f, 0.5f, 0.75f, 1f))
        val (ow, oh) = spec.orientedSize(1200, 800)
        val m = PhotoRenderer.orientationMatrix(1200, 800, spec)
        m.postTranslate(-spec.crop.left * ow, -spec.crop.top * oh)
        // 남길 영역의 왼쪽 위(300, 400)가 (0,0)으로.
        val (x, y) = mapPoint(m, 300f, 400f)
        assertEquals(0f, x, 0.01f)
        assertEquals(0f, y, 0.01f)
        // 그리고 남길 영역의 오른쪽 아래(900, 800)가 출력 크기(600, 400)로.
        val (x2, y2) = mapPoint(m, 900f, 800f)
        assertEquals(600f, x2, 0.01f)
        assertEquals(400f, y2, 0.01f)
    }

    @Test
    fun rotateThenCropKeepsTheSameCornerOfThePhoto() {
        // 90도 돌린 뒤 자르기 — 자르기 영역도 같이 돌아가므로 같은 부분이 남는다.
        var spec = EditSpec(crop = CropRect(0f, 0f, 0.5f, 1f)).withRotationAdded(90)
        // 왼쪽 절반을 잘라 두고 90도 돌리면, 그 부분은 위쪽 절반이 된다.
        assertEquals(0f, spec.crop.left, 0.0001f)
        assertEquals(0f, spec.crop.top, 0.0001f)
        assertEquals(1f, spec.crop.right, 0.0001f)
        assertEquals(0.5f, spec.crop.bottom, 0.0001f)
        spec = spec.withCrop(CropRect())
    }
}
