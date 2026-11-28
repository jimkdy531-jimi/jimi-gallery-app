package com.kimdongyun.jimigallery

import android.content.Context
import com.kimdongyun.jimigallery.core.UploadProgress
import com.kimdongyun.jimigallery.core.UploadStatus

/**
 * '지미에게 정리 맡기기' 작업 한 건의 상태.
 * 앱(Activity)과 백그라운드 서비스가 같이 읽고 쓴다.
 *
 * v1.0.3: SD 카드 적용(복사)도 같은 저장소에 남긴다.
 * - [op] 이 APPLY 면 total/done 은 '복사한 장수'를 뜻한다(업로드와 구분).
 * - [currentFolder] 는 지금 복사 중인 폴더 이름(알림·진행 카드에 표시).
 * - 복사가 끝나면 지울 원본 목록을 [JimiJobStore.savePendingDeleteIds] 로 따로 남겨,
 *   앱을 다시 열었을 때 삭제 확인창을 띄울 수 있게 한다.
 */
data class JimiJob(
    val status: UploadStatus = UploadStatus.IDLE,
    val sessionId: String? = null,
    val total: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
    val error: String? = null,
    val updatedAt: Long = 0L,
    val lastCheckAt: Long = 0L,
    val serverCount: Int = 0,
    val planTotal: Int = 0,
    val planFolders: Int = 0,
    val planSummary: String = "",
    /** 이 작업이 무엇이었는지: [OP_UPLOAD] 또는 [OP_APPLY] */
    val op: String = OP_UPLOAD,
    /** 복사 중인 폴더 이름(진행 카드·알림) */
    val currentFolder: String = ""
) {
    val percent: Int get() = UploadProgress.percent(done, total)
    val isUploading: Boolean get() = status == UploadStatus.UPLOADING
    val isApplying: Boolean get() = status == UploadStatus.APPLYING
    val isApplyOp: Boolean get() = op == OP_APPLY

    /** 진행 바에 넣을 값(0~100). 대기·완료 상태는 100. */
    val barPercent: Int
        get() = when (status) {
            UploadStatus.IDLE -> 0
            UploadStatus.UPLOADING, UploadStatus.APPLYING, UploadStatus.FAILED -> percent
            else -> 100
        }

    fun withPlan(total: Int, folders: Int, summary: String): JimiJob =
        copy(
            status = UploadStatus.READY, planTotal = total, planFolders = folders,
            planSummary = summary, updatedAt = System.currentTimeMillis()
        )

    companion object {
        const val OP_UPLOAD = "upload"
        const val OP_APPLY = "apply"
    }
}

/**
 * [JimiJob] 을 SharedPreferences 에 영속 저장한다.
 * 서비스(백그라운드)와 화면이 동시에 만질 수 있어 저장은 한 잠금으로 직렬화한다.
 */
class JimiJobStore(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences("jimi_gallery", Context.MODE_PRIVATE)

    fun load(): JimiJob = synchronized(LOCK) {
        JimiJob(
            status = UploadStatus.fromName(sp.getString(KEY_STATUS, null)),
            sessionId = sp.getString(KEY_SESSION, null),
            total = sp.getInt(KEY_TOTAL, 0),
            done = sp.getInt(KEY_DONE, 0),
            failed = sp.getInt(KEY_FAILED, 0),
            error = sp.getString(KEY_ERROR, null),
            updatedAt = sp.getLong(KEY_UPDATED, 0L),
            lastCheckAt = sp.getLong(KEY_CHECKED, 0L),
            serverCount = sp.getInt(KEY_SERVER_COUNT, 0),
            planTotal = sp.getInt(KEY_PLAN_TOTAL, 0),
            planFolders = sp.getInt(KEY_PLAN_FOLDERS, 0),
            planSummary = sp.getString(KEY_PLAN_SUMMARY, "") ?: "",
            op = sp.getString(KEY_OP, JimiJob.OP_UPLOAD) ?: JimiJob.OP_UPLOAD,
            currentFolder = sp.getString(KEY_CURRENT_FOLDER, "") ?: ""
        )
    }

    fun save(job: JimiJob) = synchronized(LOCK) {
        sp.edit()
            .putString(KEY_STATUS, job.status.name)
            .putString(KEY_SESSION, job.sessionId)
            .putInt(KEY_TOTAL, job.total)
            .putInt(KEY_DONE, job.done)
            .putInt(KEY_FAILED, job.failed)
            .putString(KEY_ERROR, job.error)
            .putLong(KEY_UPDATED, if (job.updatedAt > 0) job.updatedAt else System.currentTimeMillis())
            .putLong(KEY_CHECKED, job.lastCheckAt)
            .putInt(KEY_SERVER_COUNT, job.serverCount)
            .putInt(KEY_PLAN_TOTAL, job.planTotal)
            .putInt(KEY_PLAN_FOLDERS, job.planFolders)
            .putString(KEY_PLAN_SUMMARY, job.planSummary)
            .putString(KEY_OP, job.op)
            .putString(KEY_CURRENT_FOLDER, job.currentFolder)
            .commit()
    }

    /** 이 작업으로 보내는 사진 ID 목록(이어서 업로드에 쓴다). */
    fun jobIds(): List<Long> = synchronized(LOCK) {
        (sp.getString(KEY_IDS, null) ?: return@synchronized emptyList())
            .split(",")
            .mapNotNull { it.trim().toLongOrNull() }
    }

    fun saveJobIds(ids: List<Long>) = synchronized(LOCK) {
        sp.edit().putString(KEY_IDS, ids.joinToString(",")).commit()
    }

    // ------------------------------------------------------------ 원본 정리 대기열
    /**
     * SD 카드로 복사가 끝나 지울 수 있는 원본 사진 ID.
     * 복사가 백그라운드에서 끝난 뒤 앱을 다시 열어도 남아 있어야 하므로 따로 저장한다.
     */
    fun pendingDeleteIds(): List<Long> = synchronized(LOCK) {
        (sp.getString(KEY_PENDING_DELETE, null) ?: return@synchronized emptyList())
            .split(",")
            .mapNotNull { it.trim().toLongOrNull() }
    }

    fun savePendingDeleteIds(ids: List<Long>) = synchronized(LOCK) {
        if (ids.isEmpty()) {
            sp.edit().remove(KEY_PENDING_DELETE).commit()
        } else {
            sp.edit().putString(KEY_PENDING_DELETE, ids.joinToString(",")).commit()
        }
    }

    /** 확인창에서 지운 사진만 대기열에서 뺀다(나머지는 그대로 남겨 이어서 정리). */
    fun removePendingDeleteIds(done: Collection<Long>) = synchronized(LOCK) {
        if (done.isEmpty()) return@synchronized
        val left = pendingDeleteIds().filterNot { done.contains(it) }
        if (left.isEmpty()) sp.edit().remove(KEY_PENDING_DELETE).commit()
        else sp.edit().putString(KEY_PENDING_DELETE, left.joinToString(",")).commit()
    }

    fun clearPendingDelete() = synchronized(LOCK) {
        sp.edit().remove(KEY_PENDING_DELETE).commit()
    }

    fun clear() = synchronized(LOCK) {
        sp.edit()
            .remove(KEY_STATUS).remove(KEY_SESSION).remove(KEY_TOTAL).remove(KEY_DONE)
            .remove(KEY_FAILED).remove(KEY_ERROR).remove(KEY_UPDATED).remove(KEY_CHECKED)
            .remove(KEY_SERVER_COUNT).remove(KEY_PLAN_TOTAL).remove(KEY_PLAN_FOLDERS)
            .remove(KEY_PLAN_SUMMARY).remove(KEY_IDS).remove(KEY_OP).remove(KEY_CURRENT_FOLDER)
            .commit()
        // 원본 정리 대기열은 남긴다 — 세션을 지워도 SD 카드에 복사된 원본은 정리해야 한다.
    }

    companion object {
        private val LOCK = Any()
        private const val KEY_STATUS = "job_status"
        private const val KEY_SESSION = "job_session"
        private const val KEY_TOTAL = "job_total"
        private const val KEY_DONE = "job_done"
        private const val KEY_FAILED = "job_failed"
        private const val KEY_ERROR = "job_error"
        private const val KEY_UPDATED = "job_updated_at"
        private const val KEY_CHECKED = "job_last_check_at"
        private const val KEY_SERVER_COUNT = "job_server_count"
        private const val KEY_PLAN_TOTAL = "job_plan_total"
        private const val KEY_PLAN_FOLDERS = "job_plan_folders"
        private const val KEY_PLAN_SUMMARY = "job_plan_summary"
        private const val KEY_IDS = "job_photo_ids"
        private const val KEY_OP = "job_op"
        private const val KEY_CURRENT_FOLDER = "job_current_folder"
        private const val KEY_PENDING_DELETE = "apply_pending_delete"
    }
}
