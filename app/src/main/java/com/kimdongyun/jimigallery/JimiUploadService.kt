package com.kimdongyun.jimigallery

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.kimdongyun.jimigallery.core.ThumbFailure
import com.kimdongyun.jimigallery.core.UploadGuard
import com.kimdongyun.jimigallery.core.UploadItem
import com.kimdongyun.jimigallery.core.UploadProgress
import com.kimdongyun.jimigallery.core.UploadStatus
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 화면이 살아 있는 동안에만 돌던 '지미에게 정리 맡기기' 업로드를 백그라운드로 옮긴 서비스.
 *
 * - 썸네일 생성 + 서버 업로드를 포그라운드 서비스(알림 진행률)에서 돌린다.
 *   사용자가 앱을 나가거나 화면을 꺼도, 홈으로 갔다 돌아와도 업로드가 끊기지 않는다.
 * - 진행 상태(세션 ID, 전체/완료 장수, 상태, 마지막 오류·갱신 시각)는 [JimiJobStore] 로 폰에 남겨
 *   앱을 다시 열었을 때 그대로 복원된다.
 * - 이미 진행 중이면 새로 시작하지 않는다(중복 시작 방지).
 */
class JimiUploadService : Service() {

    private var worker: Thread? = null
    private var wake: PowerManager.WakeLock? = null

    @Volatile
    private var cancelRequested = false

    private val store by lazy { JimiJobStore(this) }
    private val prefs by lazy { AppPrefs(this) }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_CANCEL) {
            cancelRequested = true
            return START_NOT_STICKY
        }

        val ids = intent?.getLongArrayExtra(EXTRA_IDS)?.toList().orEmpty()
        if (running) {
            // 이미 진행 중 — 중복 시작하지 않고 알림만 최신 상태로 맞춘다.
            val job = store.load()
            startForegroundSafe(
                if (job.isUploading) UploadProgress.uploadLabel(job.done, job.total)
                else "업로드 준비 중…",
                job.barPercent, job.done > 0 || job.total > 0
            )
            return START_NOT_STICKY
        }
        if (ids.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }

        running = true
        cancelRequested = false
        startForegroundSafe("사진 목록을 준비하는 중…", 0, false)
        val t = Thread { runUpload(ids) }
        worker = t
        t.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 업로드
    private fun runUpload(ids: List<Long>) {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jimi:gallery-upload")
        lock.setReferenceCounted(false)
        wake = lock
        try {
            lock.acquire(30L * 60L * 1000L)

            if (prefs.apiToken.isBlank()) {
                markFailed("설정에서 API 토큰을 먼저 넣어 주세요.")
                return
            }
            val photos = PhotoRepository(this).loadByIds(ids)
            if (photos.isEmpty()) {
                markFailed("보낼 사진을 찾지 못했습니다. 사진 접근 권한을 확인해 주세요.")
                return
            }

            val prev = store.load()
            val samePlan = prev.sessionId != null &&
                prev.total == photos.size &&
                store.jobIds() == ids &&
                prev.status != UploadStatus.APPLIED
            val resume = samePlan && prev.done > 0 && prev.done < photos.size
            // 0장으로 끝난 실패는 같은 세션을 다시 썼다 — 빈 세션이 계속 쌓이지 않게.
            val reuseEmpty = samePlan && prev.done == 0 && prev.serverCount == 0

            val client = JimiClient(prefs.serverUrl, prefs.apiToken)
            val sid = if (resume || reuseEmpty) {
                prev.sessionId!!
            } else {
                client.createSession("${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE}")
            }
            prefs.sessionId = sid
            store.saveJobIds(ids)

            var job = JimiJob(
                status = UploadStatus.UPLOADING,
                sessionId = sid,
                total = photos.size,
                done = if (resume) prev.done else 0,
                updatedAt = System.currentTimeMillis()
            )
            store.save(job)
            publish(job, resume)

            var done = job.done
            var uploaded = 0          // 이번 실행에서 실제로 서버에 올라간 장수
            var failedCount = 0       // 썸네일을 만들지 못한 장수(전체)
            val failures = ArrayList<ThumbFailure>()  // 화면에 보여 줄 실패 사유(최대 MAX_KEEP)
            val notes = ArrayList<String>()           // 서버 저장 수·권한 상태 같은 덧붙임
            for (batch in photos.drop(done).chunked(BATCH)) {
                if (cancelRequested) {
                    markFailed("사용자가 취소했습니다.")
                    return
                }
                val items = ArrayList<UploadItem>(batch.size)
                for (p in batch) {
                    val r = ThumbnailBuilder.buildWithError(applicationContext, p)
                    val item = r.item
                    if (item != null) {
                        items.add(item)
                    } else {
                        failedCount++
                        val failure = r.failure
                        if (failure != null && failures.size < MAX_KEEP) failures.add(failure)
                    }
                }
                if (items.isNotEmpty()) {
                    val stored = client.uploadPhotos(sid, items)
                    uploaded += items.size
                    if (stored < items.size) {
                        notes.add("서버 저장 ${stored}/${items.size}장")
                    }
                }
                done += batch.size
                job = job.copy(
                    done = done,
                    failed = failedCount,
                    updatedAt = System.currentTimeMillis()
                )
                store.save(job)
                publish(job, false)
                if (!lock.isHeld) lock.acquire(30L * 60L * 1000L)
            }

            // 마지막 확인: 서버가 실제로 몇 장 갖고 있는지(photo_count)를 본다.
            // 이 값이 0 이면 우리가 '올렸다'고 생각해도 완료로 넘기지 않는다.
            val info = try {
                client.sessionInfo(sid)
            } catch (e: Exception) {
                null
            }
            val serverCount = info?.photoCount ?: uploaded
            if (info != null && info.photoCount <= 0 && uploaded > 0) {
                notes.add("서버 확인 결과 0장")
            }
            accessNotice()?.let { notes.add(it) }

            val verdict = UploadGuard.verdict(
                total = photos.size,
                uploaded = serverCount,
                failures = failures,
                notes = notes,
                failedCount = failedCount
            )
            if (!verdict.complete) {
                // 0장 업로드 — 절대 '지미 분류 대기'(100%)로 넘기지 않는다.
                // 진행률도 실제 올라간 장수(0)로 낮춰 '100% 완료'와 헷갈리지 않게 한다.
                store.save(
                    job.copy(
                        done = verdict.uploaded,
                        failed = verdict.failed,
                        serverCount = serverCount,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                markFailed(verdict.error ?: "사진을 1장도 올리지 못했습니다.")
                return
            }

            job = job.copy(
                status = UploadStatus.WAITING_JIMI,
                done = photos.size,
                failed = verdict.failed,
                error = verdict.error,
                serverCount = serverCount,
                updatedAt = System.currentTimeMillis()
            )
            store.save(job)
            publish(job, false)
            showFinishedNotification(serverCount)
        } catch (e: Exception) {
            markFailed(e.message ?: e.javaClass.simpleName)
        } catch (e: OutOfMemoryError) {
            markFailed("사진이 너무 많아 메모리가 부족했습니다. 나눠서 보내 주세요.")
        } finally {
            if (lock.isHeld) lock.release()
            wake = null
            running = false
            stopForegroundCompat()
            stopSelf()
            JimiUploadBus.notifyChanged()
        }
    }

    /** '일부 사진만 허용' 같은 권한 상태를 실패 안내에 덧붙인다. */
    private fun accessNotice(): String? = when (PhotoRepository(this).accessState()) {
        PhotoAccess.PARTIAL_SELECTED ->
            "사진 접근이 '일부 사진만 허용' 상태입니다. 설정에서 '모든 사진 허용'으로 바꾸면 전체 사진을 보낼 수 있습니다"
        PhotoAccess.NONE -> "사진 접근 권한이 없습니다"
        PhotoAccess.ALL -> null
    }

    private fun markFailed(message: String) {
        val prev = store.load()
        val job = prev.copy(
            status = UploadStatus.FAILED,
            error = message,
            updatedAt = System.currentTimeMillis()
        )
        store.save(job)
        publish(job, false)
        showFailedNotification(job, message)
    }

    // ------------------------------------------------------------------ 알림
    private fun publish(job: JimiJob, resuming: Boolean) {
        val text = when (job.status) {
            UploadStatus.UPLOADING -> UploadProgress.uploadLabel(job.done, job.total)
            UploadStatus.WAITING_JIMI -> {
                val count = if (job.serverCount > 0) job.serverCount else job.total
                "업로드 완료 · ${count}장 (지미 분류 대기)" +
                    if (job.failed > 0) " · ${job.failed}장 건너뜀" else ""
            }
            UploadStatus.FAILED -> UploadProgress.failedLabel(job.done, job.total)
            else -> "${job.total}장"
        }
        startForegroundSafe(
            if (resuming) "이어서 보내는 중 · $text" else text,
            job.barPercent,
            job.total > 0
        )
        JimiUploadBus.notifyChanged()
    }

    private fun startForegroundSafe(text: String, percent: Int, determinate: Boolean) {
        val n = buildNotification(text, percent, determinate)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ONGOING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ONGOING, n)
        }
    }

    private fun buildNotification(text: String, percent: Int, determinate: Boolean): Notification {
        val builder = Notification.Builder(this, CHANNEL_ID)
        builder
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("지미에게 사진 보내는 중")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(openAppIntent())
            .addAction(
                Notification.Action.Builder(null, "취소", cancelIntent()).build()
            )
        if (determinate) {
            builder.setProgress(100, percent.coerceIn(0, 100), false)
            builder.setSubText("화면을 나가도 계속 진행됩니다 · $percent%")
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun showFinishedNotification(count: Int) {
        val n = baseSimpleNotification()
            .setContentTitle("지미에게 보내기 완료")
            .setContentText("썸네일 ${count}장 업로드 완료 · 지미가 분류표를 만들면 '지미' 탭에서 확인하세요")
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        post(NOTIF_DONE, n)
    }

    private fun showFailedNotification(job: JimiJob, message: String) {
        val n = baseSimpleNotification()
            .setContentTitle("지미에게 보내기 중단")
            .setContentText("${job.done} / ${job.total}장에서 멈췄습니다 · $message")
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        post(NOTIF_DONE, n)
    }

    private fun baseSimpleNotification(): Notification.Builder {
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setShowWhen(true)
            .setContentIntent(openAppIntent())
    }

    private fun post(id: Int, n: Notification) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(id, n)
        } catch (e: Exception) {
            // 알림 권한이 없으면 조용히 넘어간다(업로드 자체는 이미 끝났다).
        }
    }

    private fun openAppIntent(): PendingIntent {
        val i = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_START_TAB, MainActivity.TAB_JIMI)
        }
        return PendingIntent.getActivity(this, 10, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun cancelIntent(): PendingIntent {
        val i = Intent(this, JimiUploadService::class.java).setAction(ACTION_CANCEL)
        return PendingIntent.getService(this, 11, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(CHANNEL_ID, "지미 사진 정리", NotificationManager.IMPORTANCE_LOW)
        ch.description = "지미 갤러리가 사진 썸네일을 서버로 보내는 동안 진행률을 보여 줍니다."
        ch.setShowBadge(false)
        ch.enableVibration(false)
        ch.setSound(null, null)
        nm.createNotificationChannel(ch)
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    companion object {
        const val ACTION_START = "com.kimdongyun.jimigallery.action.UPLOAD_START"
        const val ACTION_CANCEL = "com.kimdongyun.jimigallery.action.UPLOAD_CANCEL"
        const val EXTRA_IDS = "photo_ids"
        private const val CHANNEL_ID = "jimi_upload"
        private const val NOTIF_ONGOING = 4101
        private const val NOTIF_DONE = 4102
        private const val BATCH = 8

        /** 화면에 남길 실패 사유 최대 개수(나머지는 건수로만 센다). */
        private const val MAX_KEEP = 20

        /** 지금 업로드가 돌고 있는지. 화면·중복 시작 판단에 쓴다. */
        @Volatile
        var running: Boolean = false
            private set

        fun start(context: Context, ids: LongArray) {
            val i = Intent(context, JimiUploadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_IDS, ids)
            }
            context.startForegroundService(i)
        }

        fun cancel(context: Context) {
            val i = Intent(context, JimiUploadService::class.java).setAction(ACTION_CANCEL)
            try {
                context.startService(i)
            } catch (e: Exception) {
                // 이미 끝났으면 무시
            }
        }
    }
}

/**
 * 서비스(백그라운드 스레드)와 화면 사이의 진행률 알림 통로.
 * 업로드([JimiUploadService])와 SD 카드 정리([JimiApplyService])가 같이 쓴다.
 * 화면이 살아 있으면 진행 바를 다시 그린다.
 */
object JimiUploadBus {
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun add(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun remove(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun notifyChanged() {
        for (l in listeners) {
            try {
                l()
            } catch (e: Exception) {
                // 화면이 이미 사라졌으면 무시
            }
        }
    }
}
