package com.kimdongyun.jimigallery.core

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 사진 편집 상태(회전·반전·자르기·색 조절). v2.1.0
 *
 * 화면 미리보기와 저장 모두 이 값 하나로 그리므로, 미리보기와 저장 결과가 어긋나지 않는다.
 * 값은 모두 "지금 방향(회전·반전이 적용된) 사진" 기준이다.
 */
data class EditSpec(
    /** 시계 방향 회전 각도(0·90·180·270). */
    val rotation: Int = 0,
    /** 좌우 반전. */
    val flipH: Boolean = false,
    /** 자르기 영역 — 회전·반전된 사진 안에서 0~1 비율. */
    val crop: CropRect = CropRect(),
    val adjust: AdjustSpec = AdjustSpec(),
    /** v2.2.0: 필터 프리셋([FilterPreset.ALL] 안의 자리). 0 이면 원본. */
    val filterIndex: Int = 0,
    /** v2.2.0: 모자이크 영역(가린 곳). */
    val mosaic: List<MosaicRegion> = emptyList(),
    /** v2.2.0: 얹은 글자. */
    val texts: List<TextStamp> = emptyList(),
    /** v2.2.0: 손으로 그린 선. */
    val strokes: List<DrawStroke> = emptyList()
) {
    /** 지금 고른 필터. */
    val filter: FilterPreset get() = FilterPreset.at(filterIndex)

    val isIdentity: Boolean
        get() = rotation % 360 == 0 && !flipH && crop.isFull && adjust.isNeutral &&
            filter.isNeutral && mosaic.isEmpty() && texts.none { it.isUsable } &&
            strokes.none { it.isUsable }

    /** 편집(밝기·대비·채도)과 필터를 합친 색 행렬. */
    fun colorMatrix(): FloatArray = filter.combinedWith(adjust)

    /** 회전만 되돌린 상태인지(자르기·색 조절은 남긴다). */
    fun withRotationAdded(degrees: Int): EditSpec {
        val step = ((rotation + degrees) % 360 + 360) % 360
        // 사진을 돌리면 자르기 영역도 같이 돌려야 같은 부분이 남는다.
        val turned = if (degrees % 360 == 0) crop else crop.rotated(degrees)
        return copy(rotation = step, crop = turned)
    }

    fun withFlip(): EditSpec = copy(flipH = !flipH, crop = crop.flipped())

    fun withCrop(rect: CropRect): EditSpec = copy(crop = rect.normalized())

    fun withAdjust(value: AdjustSpec): EditSpec = copy(adjust = value)

    fun withFilter(index: Int): EditSpec =
        copy(filterIndex = index.coerceIn(0, FilterPreset.ALL.size - 1))

    fun withMosaicAdded(region: MosaicRegion): EditSpec {
        val clean = region.normalized()
        return if (clean.isUsable) copy(mosaic = mosaic + clean) else this
    }

    fun withTextAdded(stamp: TextStamp): EditSpec {
        val clean = stamp.normalized()
        return if (clean.isUsable) copy(texts = texts + clean) else this
    }

    fun withStrokeAdded(stroke: DrawStroke): EditSpec =
        if (stroke.isUsable) copy(strokes = strokes + stroke) else this

    /** 마지막에 얹은 것 하나를 지운다(되돌리기). */
    fun withLastStampRemoved(): EditSpec = when {
        strokes.isNotEmpty() -> copy(strokes = strokes.dropLast(1))
        texts.isNotEmpty() -> copy(texts = texts.dropLast(1))
        mosaic.isNotEmpty() -> copy(mosaic = mosaic.dropLast(1))
        else -> this
    }

    /** 회전·반전만 되돌린다(자르기·색 조절 유지). */
    fun withoutOrientation(): EditSpec = copy(rotation = 0, flipH = false, crop = crop.unrotatedBack(rotation))

    /** 이 사진을 그대로 두는 값으로. */
    fun reset(): EditSpec = EditSpec()

    /** 회전·반전이 적용된 사진 크기. */
    fun orientedSize(srcW: Int, srcH: Int): Pair<Int, Int> =
        if (rotation % 180 == 90) srcH to srcW else srcW to srcH

    /** 저장될 사진 크기(자르기 적용). */
    fun outputSize(srcW: Int, srcH: Int): Pair<Int, Int> {
        val (ow, oh) = orientedSize(srcW, srcH)
        val w = (crop.width * ow).roundToInt().coerceAtLeast(1)
        val h = (crop.height * oh).roundToInt().coerceAtLeast(1)
        return w to h
    }

    /** 미리보기·저장에 쓸 한 줄 설명(사용자에게 보여 줄 요약). */
    fun summary(): String {
        val parts = ArrayList<String>()
        if (rotation % 360 != 0) parts.add("${rotation % 360}° 회전")
        if (flipH) parts.add("좌우 반전")
        if (!crop.isFull) parts.add("자르기")
        if (!adjust.isNeutral) parts.add("밝기·대비·채도")
        if (!filter.isNeutral) parts.add("필터 ${filter.name}")
        if (mosaic.isNotEmpty()) parts.add("모자이크 ${mosaic.size}")
        if (texts.isNotEmpty()) parts.add("글자 ${texts.size}")
        if (strokes.isNotEmpty()) parts.add("그리기 ${strokes.size}")
        return if (parts.isEmpty()) "바꾼 것 없음" else parts.joinToString(" · ")
    }
}

/** 사진 안의 자르기 영역(0~1 비율). */
data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val isFull: Boolean
        get() = left <= 0.0005f && top <= 0.0005f && right >= 0.9995f && bottom >= 0.9995f

    /** 0~1 안으로 밀어 넣고 최소 크기를 지킨다. */
    fun normalized(minSize: Float = CropMath.MIN_SIZE): CropRect {
        var l = left.coerceIn(0f, 1f)
        var t = top.coerceIn(0f, 1f)
        var r = right.coerceIn(0f, 1f)
        var b = bottom.coerceIn(0f, 1f)
        if (r - l < minSize) {
            val mid = (r + l) / 2f
            l = (mid - minSize / 2f).coerceIn(0f, 1f - minSize)
            r = l + minSize
        }
        if (b - t < minSize) {
            val mid = (b + t) / 2f
            t = (mid - minSize / 2f).coerceIn(0f, 1f - minSize)
            b = t + minSize
        }
        return CropRect(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), r.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    /** 시계 방향 회전에 맞춰 자르기 영역도 돌린다. */
    fun rotated(degrees: Int): CropRect = when (((degrees % 360) + 360) % 360) {
        90 -> CropRect(1f - bottom, left, 1f - top, right)
        180 -> CropRect(1f - right, 1f - bottom, 1f - left, 1f - top)
        270 -> CropRect(top, 1f - right, bottom, 1f - left)
        else -> this
    }

    /** 회전을 되돌릴 때 자르기 영역을 같이 되돌린다. */
    fun unrotatedBack(degrees: Int): CropRect {
        val back = ((360 - (((degrees % 360) + 360) % 360)) % 360)
        return if (back == 0) this else rotated(back)
    }

    fun flipped(): CropRect = CropRect(1f - right, top, 1f - left, bottom)

    companion object {
        val FULL = CropRect()
    }
}

/** 밝기·대비·채도(-100~100). */
data class AdjustSpec(
    val brightness: Int = 0,
    val contrast: Int = 0,
    val saturation: Int = 0
) {
    val isNeutral: Boolean get() = brightness == 0 && contrast == 0 && saturation == 0

    fun clamped(): AdjustSpec = AdjustSpec(
        brightness.coerceIn(-100, 100),
        contrast.coerceIn(-100, 100),
        saturation.coerceIn(-100, 100)
    )

    /**
     * 색 행렬(4×5, 20개) — 안드로이드 [android.graphics.ColorMatrix] 와 같은 배열 순서다.
     * 채도 → 대비 → 밝기 순으로 곱한다.
     */
    fun colorMatrix(): FloatArray {
        val b = brightness.coerceIn(-100, 100) / 100f
        val c = contrast.coerceIn(-100, 100) / 100f
        val s = 1f + saturation.coerceIn(-100, 100) / 100f
        val sat = saturationMatrix(s)
        val con = contrastMatrix(1f + c, 128f * (1f - (1f + c)))
        val bri = floatArrayOf(
            1f, 0f, 0f, 0f, b * 90f,
            0f, 1f, 0f, 0f, b * 90f,
            0f, 0f, 1f, 0f, b * 90f,
            0f, 0f, 0f, 1f, 0f
        )
        return multiply(bri, multiply(con, sat))
    }

    private fun saturationMatrix(s: Float): FloatArray {
        val sr = 0.213f
        val sg = 0.715f
        val sb = 0.072f
        val inv = 1f - s
        return floatArrayOf(
            sr * inv + s, sg * inv, sb * inv, 0f, 0f,
            sr * inv, sg * inv + s, sb * inv, 0f, 0f,
            sr * inv, sg * inv, sb * inv + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    }

    private fun contrastMatrix(scale: Float, offset: Float) = floatArrayOf(
        scale, 0f, 0f, 0f, offset,
        0f, scale, 0f, 0f, offset,
        0f, 0f, scale, 0f, offset,
        0f, 0f, 0f, 1f, 0f
    )

    private fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            for (col in 0 until 5) {
                var v = 0f
                for (k in 0 until 4) v += a[row * 5 + k] * b[k * 5 + col]
                if (col == 4) v += a[row * 5 + 4]
                out[row * 5 + col] = v
            }
        }
        return out
    }

    companion object {
        val NEUTRAL = AdjustSpec()
    }
}

/** 자르기 사각형을 다루는 계산 — 화면(터치)과 테스트가 같이 쓴다. */
object CropMath {

    /** 자르기 최소 크기(사진 대비). */
    const val MIN_SIZE = 0.12f

    /** 가운데에서 가장 큰 영역. aspect 는 사진 픽셀 기준 가로/세로 비(없으면 자유). */
    fun centered(aspect: Float?, imgW: Int, imgH: Int): CropRect {
        if (aspect == null || imgW <= 0 || imgH <= 0) return CropRect.FULL
        // 0~1 좌표에서 폭 w 를 차지할 때 높이는 w * (imgW/imgH) / aspect 다.
        val ratio = imgW.toFloat() / imgH.toFloat() / aspect
        var wFrac = 1f
        var hFrac = wFrac * ratio
        if (hFrac > 1f) {
            hFrac = 1f
            wFrac = hFrac / ratio
        }
        val l = (1f - wFrac) / 2f
        val t = (1f - hFrac) / 2f
        return CropRect(l, t, l + wFrac, t + hFrac)
    }

    /**
     * rect 를 aspect 에 맞춘다. anchor 는 고정할 점(0~1, 기본 가운데).
     * [drivenByHeight] 면 높이에 맞춰 폭을 정한다(위·아래 변을 끌 때).
     */
    fun withAspect(
        rect: CropRect,
        aspect: Float?,
        imgW: Int,
        imgH: Int,
        anchorX: Float = 0.5f,
        anchorY: Float = 0.5f,
        drivenByHeight: Boolean = false
    ): CropRect {
        if (aspect == null || imgW <= 0 || imgH <= 0) return rect.normalized()
        val ratio = imgW.toFloat() / imgH.toFloat() / aspect // 폭 1 대비 높이
        var w: Float
        var h: Float
        if (drivenByHeight) {
            h = rect.height.coerceIn(MIN_SIZE, 1f)
            w = h / ratio
            if (w > 1f) {
                w = 1f
                h = w * ratio
            }
            if (w < MIN_SIZE) {
                w = MIN_SIZE
                h = w * ratio
            }
        } else {
            w = rect.width.coerceIn(MIN_SIZE, 1f)
            h = w * ratio
            if (h > 1f) {
                h = 1f
                w = h / ratio
            }
            if (h < MIN_SIZE) {
                h = MIN_SIZE
                w = h / ratio
            }
        }
        val fx = if (rect.width <= 0f) 0.5f else (anchorX - rect.left) / rect.width
        val fy = if (rect.height <= 0f) 0.5f else (anchorY - rect.top) / rect.height
        var l = anchorX - w * fx
        var t = anchorY - h * fy
        l = l.coerceIn(0f, (1f - w).coerceAtLeast(0f))
        t = t.coerceIn(0f, (1f - h).coerceAtLeast(0f))
        return CropRect(l, t, (l + w).coerceAtMost(1f), (t + h).coerceAtMost(1f))
    }

    /** rect 를 (dx, dy)만큼 옮긴다(0~1 안). */
    fun moved(rect: CropRect, dx: Float, dy: Float): CropRect {
        val w = rect.width
        val h = rect.height
        val l = (rect.left + dx).coerceIn(0f, (1f - w).coerceAtLeast(0f))
        val t = (rect.top + dy).coerceIn(0f, (1f - h).coerceAtLeast(0f))
        return CropRect(l, t, l + w, t + h)
    }

    /**
     * 손잡이([handle])를 (dx, dy)만큼 끈다. handle: 0 좌상, 1 우상, 2 좌하, 3 우하,
     * 4 위, 5 아래, 6 왼쪽, 7 오른쪽. 반대쪽 점은 고정한다.
     */
    fun resized(
        rect: CropRect,
        handle: Int,
        dx: Float,
        dy: Float,
        aspect: Float?,
        imgW: Int,
        imgH: Int
    ): CropRect {
        var l = rect.left
        var t = rect.top
        var r = rect.right
        var b = rect.bottom
        when (handle) {
            0 -> { l += dx; t += dy }
            1 -> { r += dx; t += dy }
            2 -> { l += dx; b += dy }
            3 -> { r += dx; b += dy }
            4 -> t += dy
            5 -> b += dy
            6 -> l += dx
            7 -> r += dx
        }
        l = l.coerceIn(0f, 1f)
        r = r.coerceIn(0f, 1f)
        t = t.coerceIn(0f, 1f)
        b = b.coerceIn(0f, 1f)
        if (r - l < MIN_SIZE) {
            if (handle == 0 || handle == 2 || handle == 6) l = (r - MIN_SIZE).coerceAtLeast(0f) else r = (l + MIN_SIZE).coerceAtMost(1f)
        }
        if (b - t < MIN_SIZE) {
            if (handle == 0 || handle == 1 || handle == 4) t = (b - MIN_SIZE).coerceAtLeast(0f) else b = (t + MIN_SIZE).coerceAtMost(1f)
        }
        val out = CropRect(l, t, r, b)
        if (aspect == null || imgW <= 0 || imgH <= 0) return out
        // 비율 고정: 고정점(반대쪽)을 anchor 로 다시 맞춘다.
        // 위·아래 변을 끌었으면 높이가 기준, 좌우 변·모서리는 폭이 기준이다.
        val verticalOnly = handle == 4 || handle == 5
        val ax = if (verticalOnly) (out.left + out.right) / 2f
        else if (handle == 0 || handle == 2 || handle == 6) out.right else out.left
        val ay = if (handle == 0 || handle == 1 || handle == 4) out.bottom else out.top
        return withAspect(out, aspect, imgW, imgH, ax, ay, drivenByHeight = verticalOnly)
    }
}

/** 편집한 사본의 파일 이름. 예: `IMG_2025_편집_20261129_103512.jpg` */
object EditNames {

    private val RESERVED = charArrayOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')

    fun copyName(originalName: String, at: java.util.Date = java.util.Date()): String {
        val dot = originalName.lastIndexOf('.')
        val base = if (dot > 0) originalName.substring(0, dot) else originalName
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.KOREA).apply {
            // 기기 시간대와 상관없이 한국 시간으로 이름을 붙인다(테스트·다른 기기에서도 같은 규칙).
            timeZone = java.util.TimeZone.getTimeZone("Asia/Seoul")
        }.format(at)
        val safeBase = base.map { if (RESERVED.contains(it)) '_' else it }.joinToString("").take(80)
        return "${safeBase}_편집_$stamp.jpg"
    }

    /** 사본을 둘 폴더. 원본 폴더가 있으면 그곳, 없으면 `Pictures/JimiGallery`. */
    fun copyFolder(relPath: String): String {
        val p = normalize(relPath)
        return when {
            p.isEmpty() -> FALLBACK_FOLDER
            isPublicFolder(p) -> if (p.endsWith("/")) p else "$p/"
            else -> FALLBACK_FOLDER
        }
    }

    /** MediaStore 가 받아 주는 공용 폴더(Android 10+ 의 RELATIVE_PATH 상위 폴더). */
    private val TOP_FOLDERS = setOf(
        "DCIM", "Pictures", "Movies", "Music", "Download", "Downloads", "Documents",
        "Podcasts", "Ringtones", "Alarms", "Notifications", "Audiobooks", "Recordings"
    )

    /** MediaStore 의 RELATIVE_PATH 로 쓸 수 없는 폴더(SD 카드의 `지미정리/…` 등)일 때 쓰는 곳. */
    const val FALLBACK_FOLDER = "Pictures/JimiGallery/"

    private fun normalize(relPath: String): String =
        relPath.trim().trim('/').replace(Regex("/+"), "/")

    /** 첫 칸이 공용 폴더 이름이면 그 안에 저장할 수 있다. */
    fun isPublicFolder(relPath: String): Boolean {
        val p = normalize(relPath)
        if (p.isEmpty()) return false
        return TOP_FOLDERS.contains(p.substringBefore('/'))
    }

    fun bytesLabel(bytes: Int): String = when {
        bytes >= 1024 * 1024 -> String.format(java.util.Locale.KOREA, "%.1f MB", bytes / 1024f / 1024f)
        else -> "${max(1, bytes / 1024)} KB"
    }
}
