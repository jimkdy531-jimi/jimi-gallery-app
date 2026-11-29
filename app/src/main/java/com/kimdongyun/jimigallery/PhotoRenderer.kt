package com.kimdongyun.jimigallery

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import com.kimdongyun.jimigallery.core.EditSpec
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 편집 값([EditSpec])을 사진에 실제로 그린다. v2.1.0
 *
 * 미리보기와 저장이 같은 함수를 쓰므로 화면에서 본 그대로 저장된다.
 * 회전·반전 → 자르기 → 색 조절 순서.
 */
object PhotoRenderer {

    /** 저장용 크기 상한(긴 변). 너무 큰 사진은 메모리를 지키기 위해 줄여서 그린다. */
    const val MAX_SAVE_SIDE = 2800

    /** 미리보기용 크기 상한. */
    const val MAX_PREVIEW_SIDE = 1600

    /** 원본 → (회전·반전된) 사진 좌표로 옮기는 행렬. 결과는 (0,0)에서 시작한다. */
    fun orientationMatrix(srcW: Int, srcH: Int, spec: EditSpec): Matrix {
        val m = Matrix()
        if (spec.flipH) m.postScale(-1f, 1f, srcW / 2f, srcH / 2f)
        val deg = ((spec.rotation % 360) + 360) % 360
        if (deg != 0) m.postRotate(deg.toFloat(), srcW / 2f, srcH / 2f)
        val box = RectF(0f, 0f, srcW.toFloat(), srcH.toFloat())
        m.mapRect(box)
        m.postTranslate(-box.left, -box.top)
        return m
    }

    /**
     * [src] 에 편집 값을 적용한 새 비트맵.
     * [filter] 가 있으면 색 조절을 그 필터로 칠한다(저장 시 ColorMatrixColorFilter).
     * [src] 는 재활용하지 않는다.
     */
    fun render(src: Bitmap, spec: EditSpec, filter: ColorFilter? = null): Bitmap {
        val w = src.width
        val h = src.height
        val (ow, oh) = spec.orientedSize(w, h)
        val crop = spec.crop.normalized()
        val outW = max(1, (crop.width * ow).roundToInt())
        val outH = max(1, (crop.height * oh).roundToInt())
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val m = orientationMatrix(w, h, spec)
        m.postTranslate(-crop.left * ow, -crop.top * oh)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        if (filter != null) paint.colorFilter = filter
        canvas.drawBitmap(src, m, paint)
        return out
    }
}
