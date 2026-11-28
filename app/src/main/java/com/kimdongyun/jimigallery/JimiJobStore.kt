package com.kimdongyun.jimigallery

import android.content.Context
import com.kimdongyun.jimigallery.core.UploadProgress
import com.kimdongyun.jimigallery.core.UploadStatus

/**
 * '지미에게 정리 맡기기' 작업 한 건의 상태.
 * 앱(Activity)과 백그라운드 서비스가 같이 읽고 쓴다.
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
    val planSummary: String = ""
) {
    val percent: Int get() = UploadProgress.percent(done, total)
    val isUploading: Boolean get() = status == UploadStatus.UPLOADING

    /** 진행 바에 넣을 값(0~100). 대기·완료 상태는 100. */
    val barPercent: Int
        get() = when (status) {
            UploadStatus.IDLE -> 0
            UploadStatus.UPLOADING, UploadStatus.FAILED -> percent
            else -> 100
        }

    fun withPlan(total: Int, folders: Int, summary: String): JimiJob =
        copy(
            status = UploadStatus.READY, planTotal = total, planFolders = folders,
            planSummary = summary, updatedAt = System.currentTimeMillis()
        )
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
            planSummary = sp.getString(KEY_PLAN_SUMMARY, "") ?: ""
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

    fun clear() = synchronized(LOCK) {
        sp.edit()
            .remove(KEY_STATUS).remove(KEY_SESSION).remove(KEY_TOTAL).remove(KEY_DONE)
            .remove(KEY_FAILED).remove(KEY_ERROR).remove(KEY_UPDATED).remove(KEY_CHECKED)
            .remove(KEY_SERVER_COUNT).remove(KEY_PLAN_TOTAL).remove(KEY_PLAN_FOLDERS)
            .remove(KEY_PLAN_SUMMARY).remove(KEY_IDS)
            .commit()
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
    }
}
