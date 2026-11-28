package com.kimdongyun.jimigallery

import com.kimdongyun.jimigallery.core.MiniJson
import com.kimdongyun.jimigallery.core.Plan
import com.kimdongyun.jimigallery.core.PlanParser
import com.kimdongyun.jimigallery.core.UploadItem
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

class ApiException(val code: Int, message: String) : IOException(message)

/** 서버 세션의 현재 상태. */
data class SessionInfo(val photoCount: Int, val planReady: Boolean, val status: String?)

/** 서울 서버의 지미 갤러리 API 클라이언트. 원본 사진은 보내지 않는다. */
class JimiClient(private val baseUrl: String, private val token: String) {

    private val base = baseUrl.trim().trimEnd('/')

    private fun connect(method: String, path: String, body: ByteArray?, contentType: String?): HttpURLConnection {
        val url = URL(base + path)
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 20000
        conn.readTimeout = 120000
        conn.setRequestProperty("X-API-Token", token)
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Accept-Encoding", "identity")
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", contentType ?: "application/json; charset=utf-8")
            conn.setFixedLengthStreamingMode(body.size)
        }
        return conn
    }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = try {
            conn.inputStream
        } catch (e: IOException) {
            conn.errorStream ?: throw e
        }
        val bytes = stream.use { it.readBytes() }
        val enc = conn.contentEncoding
        return if (enc != null && enc.contains("gzip", true)) {
            GZIPInputStream(bytes.inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }
        } else {
            bytes.toString(Charsets.UTF_8)
        }
    }

    private fun request(method: String, path: String, json: String? = null, raw: ByteArray? = null, contentType: String? = null): Pair<Int, String> {
        val body = when {
            raw != null -> raw
            json != null -> json.toByteArray(Charsets.UTF_8)
            else -> null
        }
        val conn = connect(method, path, body, contentType)
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val text = try { readBody(conn) } catch (e: IOException) { "" }
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    fun health(): String? {
        return try {
            val (code, text) = request("GET", "/health")
            if (code != 200) return null
            val o = MiniJson.obj(text) ?: return null
            if (o["ok"] == true) (o["version"] as? String) ?: "ok" else null
        } catch (e: Exception) {
            null
        }
    }

    fun createSession(device: String, note: String = ""): String {
        val payload = MiniJson.write(mapOf("device" to device, "note" to note))
        val (code, text) = request("POST", "/sessions", json = payload)
        if (code == 401) throw ApiException(401, "API 토큰이 맞지 않습니다. 설정에서 토큰을 다시 넣어 주세요.")
        if (code != 200) throw ApiException(code, "세션을 만들지 못했습니다 (HTTP $code)")
        val o = MiniJson.obj(text) ?: throw ApiException(code, "서버 응답을 읽지 못했습니다")
        return (o["session_id"] as? String) ?: throw ApiException(code, "세션 번호가 없습니다")
    }

    /** 썸네일 묶음 업로드. 성공 저장 수를 돌려준다. */
    fun uploadPhotos(sessionId: String, items: List<UploadItem>): Int {
        if (items.isEmpty()) return 0
        val list = items.map { it ->
            mapOf(
                "id" to it.photo.id.toString(),
                "name" to it.photo.name,
                "taken_at" to it.photo.time,
                "size" to it.photo.size,
                "bucket" to it.photo.bucket,
                "rel_path" to it.photo.relPath,
                "mime" to it.photo.mime,
                "width" to it.photo.width,
                "height" to it.photo.height,
                "hash" to "${it.photo.size}-${it.photo.width}x${it.photo.height}",
                "cat_guess" to it.categoryGuess,
                "thumb" to it.thumbBase64
            )
        }
        val payload = MiniJson.write(mapOf("photos" to list))
        val (code, text) = request("POST", "/sessions/$sessionId/photos", json = payload)
        if (code == 401) throw ApiException(401, "API 토큰이 맞지 않습니다.")
        if (code != 200) throw ApiException(code, "썸네일 업로드 실패 (HTTP $code)")
        val o = MiniJson.obj(text) ?: return 0
        return ((o["stored"] as? Long) ?: 0L).toInt()
    }

    /** 지미 정리안. 아직 없으면 null. */
    fun fetchPlan(sessionId: String): Pair<Plan, String>? {
        val (code, text) = request("GET", "/sessions/$sessionId/plan")
        if (code == 404) return null
        if (code == 401) throw ApiException(401, "API 토큰이 맞지 않습니다.")
        if (code != 200) throw ApiException(code, "정리안을 받지 못했습니다 (HTTP $code)")
        return PlanParser.parse(text) to text
    }

    fun sessionStatus(sessionId: String): Boolean {
        val (code, text) = request("GET", "/sessions/$sessionId")
        if (code != 200) return false
        val o = MiniJson.obj(text) ?: return false
        val s = o["session"] as? Map<*, *> ?: return false
        return s["plan_ready"] == true
    }

    /** 세션 상태(장수·정리안 준비 여부). 화면에 '현재 N장 대기 중'을 보여 주려고 쓴다. */
    fun sessionInfo(sessionId: String): SessionInfo? {
        val (code, text) = request("GET", "/sessions/$sessionId")
        if (code == 404) return null
        if (code == 401) throw ApiException(401, "API 토큰이 맞지 않습니다.")
        if (code != 200) return null
        val o = MiniJson.obj(text) ?: return null
        val s = o["session"] as? Map<*, *> ?: return null
        val count = number(s["photo_count"])
        return SessionInfo(
            photoCount = count,
            planReady = s["plan_ready"] == true,
            status = s["status"] as? String
        )
    }

    private fun number(v: Any?): Int = when (v) {
        is Long -> v.toInt()
        is Int -> v
        is Double -> v.toInt()
        is String -> v.toIntOrNull() ?: 0
        else -> 0
    }

    fun complete(sessionId: String, applied: Int) {
        val payload = MiniJson.write(mapOf("applied" to applied))
        val (code, _) = request("POST", "/sessions/$sessionId/complete", json = payload)
        if (code != 200 && code != 404) throw ApiException(code, "완료 표시 실패 (HTTP $code)")
    }

    fun deleteSession(sessionId: String) {
        val (code, _) = request("DELETE", "/sessions/$sessionId")
        if (code != 200 && code != 404) throw ApiException(code, "세션 정리 실패 (HTTP $code)")
    }

    // ---------- 드라이브 백업 대기열 ----------
    fun driveInit(name: String, folderHint: String, takenAt: Long, size: Long): String {
        val payload = MiniJson.write(
            mapOf("name" to name, "folder_hint" to folderHint, "taken_at" to takenAt, "size" to size)
        )
        val (code, text) = request("POST", "/drive", json = payload)
        if (code != 200) throw ApiException(code, "드라이브 대기열 등록 실패 (HTTP $code)")
        val o = MiniJson.obj(text) ?: throw ApiException(code, "응답 없음")
        return (o["upload_id"] as? String) ?: throw ApiException(code, "업로드 번호 없음")
    }

    fun driveChunk(uploadId: String, offset: Long, data: ByteArray) {
        val (code, _) = request(
            "PUT", "/drive/$uploadId?offset=$offset", raw = data,
            contentType = "application/octet-stream"
        )
        if (code != 200) throw ApiException(code, "사진 전송 실패 (HTTP $code)")
    }

    fun driveFinish(uploadId: String) {
        val (code, _) = request("POST", "/drive/$uploadId/finish")
        if (code != 200) throw ApiException(code, "전송 마무리 실패 (HTTP $code)")
    }

    fun driveDone(uploadId: String, drivePath: String, driveUrl: String = "") {
        val payload = MiniJson.write(mapOf("drive_path" to drivePath, "drive_url" to driveUrl))
        request("POST", "/drive/$uploadId/done", json = payload)
    }
}
