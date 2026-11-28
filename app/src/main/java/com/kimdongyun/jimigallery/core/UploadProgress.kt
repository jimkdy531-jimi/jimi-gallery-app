package com.kimdongyun.jimigallery.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 지미 업로드 작업의 상태. 앱을 나갔다 들어와도 이 값으로 진행 상황을 복원한다.
 * 순수 Kotlin 이라 JVM 단위 테스트에서 그대로 쓸 수 있다.
 */
enum class UploadStatus {
    IDLE,        // 아직 보낸 작업이 없음
    UPLOADING,   // 썸네일을 만들어 서버로 보내는 중
    WAITING_JIMI, // 업로드 완료, 지미가 분류표(정리안)를 만들기를 기다리는 중
    READY,       // 지미 정리안 도착
    APPLIED,     // SD 카드에 적용 완료
    FAILED;      // 중단·실패

    val label: String
        get() = when (this) {
            IDLE -> "대기"
            UPLOADING -> "업로드 중"
            WAITING_JIMI -> "지미 분류 대기"
            READY -> "정리안 도착"
            APPLIED -> "적용 완료"
            FAILED -> "중단·실패"
        }

    companion object {
        /** SharedPreferences 에 저장한 이름을 안전하게 되살린다. 모르는 값은 IDLE. */
        fun fromName(name: String?): UploadStatus =
            entries.firstOrNull { it.name == name } ?: IDLE
    }
}

/**
 * 진행률 계산과 화면 문구를 한 곳에 모은다.
 * 화면(Activity)·알림(Service)·테스트가 같은 문구를 쓰도록 여기서만 만든다.
 */
object UploadProgress {

    fun percent(done: Int, total: Int): Int {
        if (total <= 0) return 0
        val p = done.toLong() * 100L / total.toLong()
        return p.coerceIn(0L, 100L).toInt()
    }

    /** "35 / 120장 (29%)" — 큰 글씨로 보여 주는 건수·퍼센트 */
    fun countPercent(done: Int, total: Int): String =
        "${done.coerceAtLeast(0)} / ${total.coerceAtLeast(0)}장 (${percent(done, total)}%)"

    /** "24 / 120장 업로드 중 · 20%" — 알림과 진행 카드의 한 줄 상태 */
    fun uploadLabel(done: Int, total: Int): String =
        "${done.coerceAtLeast(0)} / ${total.coerceAtLeast(0)}장 업로드 중 · ${percent(done, total)}%"

    /** "12 / 120장 복사 중 · 10%" — SD 카드 적용 진행률 */
    fun copyLabel(done: Int, total: Int): String =
        "${done.coerceAtLeast(0)} / ${total.coerceAtLeast(0)}장 복사 중 · ${percent(done, total)}%"

    /**
     * "업로드 완료 · 지미가 분류표 작성 대기 중 (현재 120장 대기 중 · 마지막 확인 14:05:12)"
     * 지미가 아직 정리안을 올리지 않았을 때 '무반응'처럼 보이지 않게 하는 문구.
     */
    fun waitingLabel(serverCount: Int, lastCheckAt: Long): String {
        val count = if (serverCount > 0) serverCount else 0
        val inside = if (lastCheckAt > 0) {
            "현재 ${count}장 대기 중 · 마지막 확인 ${clock(lastCheckAt)}"
        } else {
            "현재 ${count}장 대기 중"
        }
        return "업로드 완료 · 지미가 분류표 작성 대기 중 ($inside)"
    }

    /** "정리안 도착! (총 120장 → 7개 폴더 분류 완료)" */
    fun readyLabel(total: Int, folders: Int): String =
        "정리안 도착! (총 ${total.coerceAtLeast(0)}장 → ${folders.coerceAtLeast(0)}개 폴더 분류 완료)"

    /** "적용 완료 · 120장 중 98장 옮김" */
    fun appliedLabel(total: Int, moved: Int, deleted: Int): String {
        val tail = if (deleted > 0) " · 원본 ${deleted}장 정리" else ""
        return "적용 완료 · ${total.coerceAtLeast(0)}장 중 ${moved.coerceAtLeast(0)}장 옮김$tail"
    }

    /** "업로드 중단 · 24 / 120장 (20%)" */
    fun failedLabel(done: Int, total: Int): String =
        "업로드 중단 · ${countPercent(done, total)}"

    /** HH:mm:ss (사용자 폰 시간대) */
    fun clock(ts: Long): String {
        if (ts <= 0) return "-"
        return SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date(ts))
    }

    /** "14:03:22" 처럼 시각만. 알림/카드 보조줄에 쓴다. */
    fun updatedSuffix(ts: Long): String = if (ts > 0) "마지막 갱신 ${clock(ts)}" else ""

    /** 진행 카드의 보조 설명(상태별). */
    fun statusNote(status: UploadStatus, updatedAt: Long, error: String?): String = when (status) {
        UploadStatus.IDLE -> "아직 보낸 작업이 없습니다. 아래 '지미에게 정리 맡기기'를 누르면 여기에 진행률이 표시됩니다."
        UploadStatus.UPLOADING -> {
            val base = "앱을 나가거나 화면을 꺼도 계속 진행됩니다."
            listOf(base, updatedSuffix(updatedAt)).filter { it.isNotBlank() }.joinToString(" · ")
        }
        UploadStatus.WAITING_JIMI -> {
            val base = "지미가 썸네일을 보고 폴더 분류표를 만드는 중입니다. 이 화면에서 자동으로 확인합니다."
            if (error.isNullOrBlank()) base else "$base\n※ $error"
        }
        UploadStatus.READY -> "아래 '지미 정리안'에서 미리보기 → 'SD 카드에 적용'을 누르면 됩니다."
        UploadStatus.APPLIED -> "정리가 끝났습니다. 필요하면 '서버 썸네일 지우기'로 서버 사본을 지울 수 있습니다."
        UploadStatus.FAILED -> error?.takeIf { it.isNotBlank() } ?: "작업이 중단되었습니다. '이어서 업로드'를 눌러 주세요."
    }

    /** 이어서 할 수 있는 중단 상태인지 */
    fun canResume(status: UploadStatus, done: Int, total: Int): Boolean =
        status == UploadStatus.FAILED && total > 0 && done > 0 && done < total

    /** Android 14+ '일부 사진만 허용' 상태 안내. */
    fun partialAccessNote(): String =
        "사진 접근이 '일부 사진만 허용' 상태입니다. 고른 사진만 보입니다. '모든 사진 허용'으로 바꾸면 전체 사진을 볼 수 있습니다."
}
