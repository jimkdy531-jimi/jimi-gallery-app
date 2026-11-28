package com.kimdongyun.jimigallery.core

/** 서버가 준 지미 정리안(JSON) 파서. */
object PlanParser {

    fun parse(json: String): Plan {
        val root = try {
            MiniJson.parse(json)
        } catch (e: Exception) {
            return Plan("", "", emptyList())
        } as? Map<*, *> ?: return Plan("", "", emptyList())
        val planNode = (root["plan"] as? Map<*, *>) ?: root
        val summary = (planNode["summary"] as? String) ?: ""
        val createdAt = (planNode["created_at"] as? String) ?: ""
        val itemsNode = planNode["items"] as? List<*> ?: emptyList<Any?>()
        val items = ArrayList<PlanItem>()
        for (n in itemsNode) {
            val o = n as? Map<*, *> ?: continue
            val id = (o["id"] ?: o["photo_id"] ?: "").toString()
            if (id.isBlank()) continue
            val action = ((o["action"] as? String) ?: "move").lowercase()
            items.add(
                PlanItem(
                    photoId = id,
                    folder = (o["folder"] as? String)?.trim() ?: "",
                    action = if (action in setOf("move", "keep", "delete", "drive")) action else "move",
                    note = (o["note"] as? String) ?: "",
                    driveBackup = o["drive_backup"] == true || action == "drive"
                )
            )
        }
        return Plan(summary, createdAt, items)
    }
}

/** 업로드 배치와 썸네일 축소 계산. */
object UploadPlanner {

    const val TARGET_LONG_SIDE = 640
    const val JPEG_QUALITY = 70

    fun batches(ids: List<String>, batchSize: Int = 8): List<List<String>> {
        if (ids.isEmpty()) return emptyList()
        val size = if (batchSize < 1) 1 else batchSize
        return ids.chunked(size)
    }

    /** BitmapFactory inSampleSize — 결과 긴 변이 target 이상이 되도록 2의 거듭제곱. */
    fun thumbSampleSize(srcW: Int, srcH: Int, target: Int = TARGET_LONG_SIDE): Int {
        if (srcW <= 0 || srcH <= 0) return 1
        var sample = 1
        var longSide = maxOf(srcW, srcH)
        while (longSide / 2 >= target) {
            longSide /= 2
            sample *= 2
        }
        return sample
    }

    /** 긴 변을 target 에 맞춘 출력 크기(비율 유지, 최소 1px). */
    fun scaledSize(srcW: Int, srcH: Int, target: Int = TARGET_LONG_SIDE): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0) return target to target
        val longSide = maxOf(srcW, srcH)
        if (longSide <= target) return srcW to srcH
        val ratio = target.toDouble() / longSide
        val w = Math.max(1, Math.round(srcW * ratio).toInt())
        val h = Math.max(1, Math.round(srcH * ratio).toInt())
        return w to h
    }
}
