package com.kimdongyun.jimigallery

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.kimdongyun.jimigallery.core.DrawStroke
import com.kimdongyun.jimigallery.core.EditSpec
import com.kimdongyun.jimigallery.core.MosaicRegion
import com.kimdongyun.jimigallery.core.TextStamp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 편집 값([EditSpec])을 사진에 실제로 그린다. v2.2.0
 *
 * 미리보기와 저장이 같은 함수를 쓰므로 화면에서 본 그대로 저장된다.
 * 회전·반전 → 자르기 → 색(밝기·대비·채도 + 필터) → 모자이크 → 그리기 → 글자 순서.
 */
object PhotoRenderer {

    /** 저장용 크기 상한(긴 변). 너무 큰 사진은 메모리를 지키기 위해 줄여서 그린다. */
    const val MAX_SAVE_SIDE = 2800

    /** 미리보기용 크기 상한. */
    const val MAX_PREVIEW_SIDE = 1600

    /** 모자이크 한 칸 크기(짧은 변 대비). */
    private const val MOSAIC_BLOCK = 0.022f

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

        // v2.2.0 — 색 위에 얹는 것들.
        applyMosaic(canvas, out, spec.mosaic, outW, outH)
        drawStrokes(canvas, spec.strokes, outW, outH)
        drawTexts(canvas, spec.texts, outW, outH)
        return out
    }

    /** 사진의 한 부분을 작은 블록으로 만들어 다시 늘려 그린다(가린 곳). */
    private fun applyMosaic(canvas: Canvas, out: Bitmap, regions: List<MosaicRegion>, w: Int, h: Int) {
        if (regions.isEmpty()) return
        val paint = Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }
        var block = (minOf(w, h) * MOSAIC_BLOCK).roundToInt()
        if (block < 6) block = 6
        for (r in regions) {
            val clean = r.normalized()
            if (!clean.isUsable) continue
            val left = (clean.left * w).roundToInt().coerceIn(0, w - 1)
            val top = (clean.top * h).roundToInt().coerceIn(0, h - 1)
            val right = (clean.right * w).roundToInt().coerceIn(left + 1, w)
            val bottom = (clean.bottom * h).roundToInt().coerceIn(top + 1, h)
            val rw = right - left
            val rh = bottom - top
            val cols = max(1, rw / block)
            val rows = max(1, rh / block)
            val crop = try {
                Bitmap.createBitmap(out, left, top, rw, rh)
            } catch (e: Exception) {
                null
            } ?: continue
            val small = try {
                Bitmap.createScaledBitmap(crop, cols, rows, false)
            } catch (e: Exception) {
                crop.recycle()
                continue
            }
            canvas.drawBitmap(small, null, RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()), paint)
            if (small !== crop) small.recycle()
            crop.recycle()
        }
    }

    /** 손으로 그린 선. */
    private fun drawStrokes(canvas: Canvas, strokes: List<DrawStroke>, w: Int, h: Int) {
        if (strokes.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        for (s in strokes) {
            if (!s.isUsable) continue
            paint.color = if (Color.alpha(s.color) == 0) Color.WHITE else s.color
            paint.strokeWidth = (s.width.coerceIn(0.001f, 0.2f) * minOf(w, h)).coerceAtLeast(2f)
            if (s.points.size == 2) {
                canvas.drawCircle(s.points[0] * w, s.points[1] * h, paint.strokeWidth / 2f, Paint(paint).apply { style = Paint.Style.FILL })
                continue
            }
            val path = Path()
            path.moveTo(s.points[0] * w, s.points[1] * h)
            var i = 2
            while (i + 1 < s.points.size) {
                path.lineTo(s.points[i] * w, s.points[i + 1] * h)
                i += 2
            }
            canvas.drawPath(path, paint)
        }
    }

    /** 얹은 글자. */
    private fun drawTexts(canvas: Canvas, texts: List<TextStamp>, w: Int, h: Int) {
        if (texts.isEmpty()) return
        for (t in texts) {
            if (!t.isUsable) continue
            val clean = t.normalized()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (Color.alpha(t.color) == 0) Color.WHITE else t.color
                textSize = (clean.size * w).coerceAtLeast(10f)
                textAlign = Paint.Align.CENTER
                typeface = if (t.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                if (t.shadow) setShadowLayer(textSize * 0.12f, 0f, textSize * 0.04f, 0x99000000.toInt())
            }
            val lines = clean.text.split("\n")
            val lineHeight = paint.textSize * 1.22f
            var y = clean.y * h
            for (line in lines) {
                canvas.drawText(line, clean.x * w, y, paint)
                y += lineHeight
            }
        }
    }

    /** 미리보기용: 주어진 크기 안에 맞는 비트맵을 만든다(메모리 보호). */
    fun renderPreview(src: Bitmap, spec: EditSpec, maxSide: Int): Bitmap {
        val (ow, oh) = spec.outputSize(src.width, src.height)
        val longSide = max(ow, oh)
        if (longSide <= maxSide) return render(src, spec, android.graphics.ColorMatrixColorFilter(spec.colorMatrix()))
        val scale = maxSide.toFloat() / longSide
        val scaled = Bitmap.createScaledBitmap(
            src,
            max(1, (src.width * scale).roundToInt()),
            max(1, (src.height * scale).roundToInt()),
            true
        )
        val out = render(scaled, spec, android.graphics.ColorMatrixColorFilter(spec.colorMatrix()))
        if (scaled !== src) scaled.recycle()
        return out
    }
}
