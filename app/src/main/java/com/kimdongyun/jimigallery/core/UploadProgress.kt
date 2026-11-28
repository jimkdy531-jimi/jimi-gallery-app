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
    APPLYING,    // 정리안을 SD 카드로 복사하는 중(백그라운드 서비스)
    APPLIED,     // SD 카드에 적용 완료
    FAILED;      // 중단·실패

    val label: String
        get() = when (this) {
            IDLE -> "대기"
            UPLOADING -> "업로드 중"
            WAITING_JIMI -> "지미 분류 대기"
            READY -> "정리안 도착"
            APPLYING -> "복사 중"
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
     * "12 / 4,683장 복사 중 · 0% · 지금: 가족·생활 2016-2017"
     * 알림·진행 카드에서 어느 폴더로 복사 중인지까지 보여 준다.
     */
    fun copyingLabel(done: Int, total: Int, folder: String): String {
        val base = copyLabel(done, total)
        return if (folder.isBlank()) base else "$base · 지금: $folder"
    }

    /** 진행 카드의 복사 상태 줄. "SD 카드로 복사 중 · 지금: 가족" */
    fun copyStateLine(folder: String): String =
        "SD 카드로 복사 중 · " + (if (folder.isBlank()) "폴더를 준비하는 중…" else "지금: $folder")

    /**
     * "SD 카드 복사 완료 · 4,600장 옮김 (이미 복사 83장)"
     * 중간에 멈췄던 복사는 이미 있는 파일을 건너뛰므로 그 수를 따로 보여 준다.
     */
    fun applyDoneLabel(total: Int, moved: Int, skipped: Int, failed: Int = 0): String {
        val sb = StringBuilder("SD 카드 복사 완료 · ${moved.coerceAtLeast(0)}장 옮김")
        if (skipped > 0) sb.append(" (이미 복사 ${skipped}장)")
        if (failed > 0) sb.append(" · ${failed}장 건너뜀")
        if (total > 0) sb.append(" / 전체 ${total}장")
        return sb.toString()
    }

    /**
     * SD 카드 적용 결과 요약. '같은 SD 카드 안에서 바로 옮김'과 '복사'를 나눠 센다.
     * 순수 값이라 단위 테스트에서 그대로 쓸 수 있다.
     */
    data class ApplyStats(
        val total: Int,
        /** 같은 SD 카드 안에서 폴더만 옮긴 장수(복사 없음) */
        val movedInSd: Int = 0,
        /** 다른 저장소에서 복사한 장수 */
        val copied: Int = 0,
        /** 대상 폴더에 이미 있어 건너뛴 장수 */
        val alreadyThere: Int = 0,
        /** 사진을 찾지 못했거나 옮기지 못한 장수 */
        val failed: Int = 0,
        /** 이전 실행이 남긴 중복 사본을 지운 수 */
        val cleaned: Int = 0,
        /** 마지막 '원본 정리'에서 지울 사진 수 */
        val toDelete: Int = 0
    ) {
        /** SD 카드에 정리가 끝난 장수 */
        val onSd: Int get() = movedInSd + copied + alreadyThere
    }

    /** "SD 카드 복사 완료 · 4,683장 SD 카드에 정리됨" + 상세 줄 */
    fun applySummary(stats: ApplyStats): String {
        val sb = StringBuilder("SD 카드 복사 완료 · ${stats.onSd.coerceAtLeast(0)}장 SD 카드에 정리됨")
        val details = ArrayList<String>()
        if (stats.movedInSd > 0) details.add("바로 옮김 ${stats.movedInSd}장")
        if (stats.copied > 0) details.add("복사 ${stats.copied}장")
        if (stats.alreadyThere > 0) details.add("이미 있음 ${stats.alreadyThere}장")
        if (stats.cleaned > 0) details.add("중복 사본 ${stats.cleaned}개 정리")
        if (stats.failed > 0) details.add("실패 ${stats.failed}장")
        if (details.isNotEmpty()) sb.append("\n").append(details.joinToString(" · "))
        if (stats.toDelete > 0) sb.append("\n원본 ${stats.toDelete}장 정리 대기")
        return sb.toString()
    }

    /** "원본 정리 대기 · 4,683장" — 복사가 끝나 지울 원본이 남아 있을 때 */
    fun pendingDeleteLabel(count: Int): String =
        "원본 정리 대기 · ${count.coerceAtLeast(0)}장"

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
        UploadStatus.APPLYING -> {
            val base = "앱을 나가거나 화면을 꺼도 계속 복사합니다. 끝나면 알림으로 알려 드립니다."
            listOf(base, updatedSuffix(updatedAt)).filter { it.isNotBlank() }.joinToString(" · ")
        }
        UploadStatus.WAITING_JIMI -> {
            val base = "지미가 썸네일을 보고 폴더 분류표를 만드는 중입니다. 이 화면에서 자동으로 확인합니다."
            if (error.isNullOrBlank()) base else "$base\n※ $error"
        }        UploadStatus.READY -> "아래 'SD 카드에 적용'을 누르면 됩니다. SD 카드에 이미 있는 사진은 복사 없이 폴더만 옮깁니다."
        UploadStatus.APPLIED -> {
            val base = "정리가 끝났습니다. 남은 원본이 있으면 '남은 옛날 원본 정리하기'를 눌러 주세요."
            if (error.isNullOrBlank()) base else "$base\n※ $error"
        }
        UploadStatus.FAILED -> error?.takeIf { it.isNotBlank() } ?: "작업이 중단되었습니다. '이어서 업로드'를 눌러 주세요."
    }

    /** 이어서 할 수 있는 중단 상태인지 */
    fun canResume(status: UploadStatus, done: Int, total: Int): Boolean =
        status == UploadStatus.FAILED && total > 0 && done > 0 && done < total

    /** Android 14+ '일부 사진만 허용' 상태 안내. */
    fun partialAccessNote(): String =
        "사진 접근이 '일부 사진만 허용' 상태입니다. 고른 사진만 보입니다. '모든 사진 허용'으로 바꾸면 전체 사진을 볼 수 있습니다."
}
