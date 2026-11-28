package com.kimdongyun.jimigallery

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.kimdongyun.jimigallery.core.PlanParser
import com.kimdongyun.jimigallery.core.UploadProgress
import com.kimdongyun.jimigallery.core.UploadStatus

/**
 * 'SD 카드에 적용'(지미 정리안 → SD 카드 복사)을 포그라운드 서비스에서 돈다.
 *
 * v1.0.2 까지는 MainActivity 의 Thread + 다이얼로그로만 돌아, 앱이 백그라운드로 내려가면
 * OS 가 스레드를 멈추거나 다이얼로그가 사라져 복사가 멈췄다(4,683장을 적용하던 중 발생).
 *
 * 이 서비스는 그 복사를 앱 밖에서 끝까지 진행한다.
 * - 알림: `복사 중 (done / total, %) · 지금: 폴더`, 진행 바, '멈추기'
 * - 진행 상태는 [JimiJobStore] 에 남겨 앱을 다시 열면 '지미' 탭 진행 카드에 그대로 보인다.
 * - 끝나면 지울 원본 ID 를 영속 저장하고 "SD 카드 복사 완료! 앱을 열어 원본 정리를 마무리해 주세요" 알림을 띄운다.
 * - 서버 `complete()` 보고도 여기서 한다(화면이 없어도 한 번만).
 * - 중간에 멈췄다 다시 적용하면 이미 복사된 파일은 [SdCardStore] 가 건너뛴다(중복 복사 없음).
 */
class JimiApplyService : Service() {

    private var worker: Thread? = null
    private var wake: PowerManager.WakeLock? = null

    @Volatile
    private var cancelRequested = false

    private var lastPublishAt = 0L
    private var lastSaveAt = 0L

    private val store by lazy { JimiJobStore(this) }
    private val prefs by lazy { AppPrefs(this) }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelRequested = true
            return START_NOT_STICKY
        }
        if (running) {
            // 이미 복사 중 — 중복 시작하지 않고 알림만 최신 상태로 맞춘다.
            publish(store.load(), force = true)
            return START_NOT_STICKY
        }
        running = true
        cancelRequested = false
        startForegroundSafe("SD 카드로 복사 준비 중…", 0, determinate = false)
        val t = Thread { runApply() }
        worker = t
        t.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 복사
    private fun runApply() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jimi:gallery-apply")
        lock.setReferenceCounted(false)
        wake = lock
        try {
            lock.acquire(WAKE_TIMEOUT_MS)

            val raw = prefs.lastPlanJson
            if (raw.isNullOrBlank()) {
                markFailed("먼저 지미 정리안을 불러와 주세요.")
                return
            }
            val tree = prefs.treeUri
            if (tree == null) {
                markFailed("먼저 SD 카드 폴더를 골라 주세요.")
                return
            }
            val plan = runCatching { PlanParser.parse(raw) }.getOrNull()
            if (plan == null || plan.items.isEmpty()) {
                markFailed("정리안이 비어 있습니다. '정리안 지금 확인'을 다시 눌러 주세요.")
                return
            }

            val sid = prefs.sessionId ?: store.load().sessionId
            val total = plan.items.size
            var job = JimiJob(
                status = UploadStatus.APPLYING,
                sessionId = sid,
                total = total,
                done = 0,
                op = JimiJob.OP_APPLY,
                planTotal = total,
                planFolders = plan.countByFolder().size,
                updatedAt = System.currentTimeMillis()
            )
            store.save(job)
            publish(job, force = true)

            val ids = plan.items.mapNotNull { it.photoId.toLongOrNull() }.distinct()
            val photos = PhotoRepository(this).loadByIds(ids).associateBy { it.id.toString() }
            if (photos.isEmpty()) {
                markFailed("정리안에 있는 사진을 찾지 못했습니다. 사진 접근 권한과 SD 카드 폴더를 확인해 주세요.")
                return
            }

            val sd = SdCardStore(applicationContext, Uri.parse(tree))
            var done = 0
            var movedInSd = 0    // 같은 SD 카드 안에서 폴더만 옮긴 장수(복사 없음)
            var copied = 0       // 다른 저장소에서 복사한 장수
            var alreadyThere = 0 // 대상 폴더에 이미 있어 건너뛴 장수
            var failed = 0       // 사진을 찾지 못했거나 옮기지 못한 장수
            var cleaned = 0      // 이전 중단이 남긴 중복 사본을 지운 수
            var lastFolder = ""
            val toDelete = LinkedHashMap<Long, Unit>()
            val handled = LinkedHashMap<String, LinkedHashSet<String>>() // 폴더 → 이번에 다룬 파일 이름

            for (item in plan.items) {
                if (cancelRequested) {
                    markStopped(done, total)
                    return
                }
                val p = photos[item.photoId]
                when (item.action) {
                    "move", "drive" -> {
                        if (p == null) {
                            failed++
                        } else {
                            val folder = item.folder.ifBlank { "일상" }
                            lastFolder = folder
                            val res = sd.applyPhoto(p, folder)
                            when (res.outcome) {
                                SdCardStore.Outcome.MOVED_IN_SD -> movedInSd++
                                SdCardStore.Outcome.COPIED -> copied++
                                SdCardStore.Outcome.ALREADY_THERE -> alreadyThere++
                                SdCardStore.Outcome.FAILED -> failed++
                            }
                            if (res.outcome != SdCardStore.Outcome.FAILED) {
                                val name = res.name.ifBlank { p.name }
                                handled.getOrPut(folder) { LinkedHashSet() }.add(name)
                            }
                            // 옮긴 사진은 이미 그 자리에 있으니 지우지 않는다.
                            // 복사했거나 옛 사본이 남아 있으면 마지막 '원본 정리' 대상이다.
                            if (res.deleteOriginal) toDelete[p.id] = Unit
                        }
                    }
                    "delete" -> if (p != null) toDelete[p.id] = Unit
                    // "keep" 는 건드리지 않는다.
                }
                done++

                val now = System.currentTimeMillis()
                if (now - lastSaveAt >= SAVE_INTERVAL_MS || done == total) {
                    lastSaveAt = now
                    job = job.copy(
                        done = done, failed = failed, currentFolder = lastFolder,
                        updatedAt = now
                    )
                    store.save(job)
                }
                if (now - lastPublishAt >= PUBLISH_INTERVAL_MS || done == total) {
                    lastPublishAt = now
                    publish(job.copy(done = done, failed = failed, currentFolder = lastFolder), force = true)
                }
                if (done % WAKE_RENEW_EVERY == 0 && !lock.isHeld) lock.acquire(WAKE_TIMEOUT_MS)
            }

            // 이전 실행(중단)이 남긴 중복 사본(`… (2).jpg`)을 이번에 다룬 이름에 한해 정리한다.
            for ((folder, names) in handled) {
                cleaned += sd.cleanupDuplicates(folder, names)
            }

            // 복사가 끝나면 지울 원본 목록을 먼저 남기고(앱을 다시 열어도 남아야 한다) 상태를 완료로 바꾼다.
            // 이전에 남아 있던 정리 대상이 있으면 지우지 않고 합쳐 둔다(아직 안 지운 원본을 잃지 않게).
            val beforePending = store.pendingDeleteIds()
            store.savePendingDeleteIds((beforePending + toDelete.keys).distinct())
            val stats = UploadProgress.ApplyStats(
                total = total,
                movedInSd = movedInSd,
                copied = copied,
                alreadyThere = alreadyThere,
                failed = failed,
                cleaned = cleaned,
                toDelete = toDelete.size
            )
            var summary = UploadProgress.applySummary(stats)
            val serverNote = reportComplete(sid, stats.onSd)
            if (serverNote != null) summary += "\n※ $serverNote"
            job = store.load().copy(
                status = UploadStatus.APPLIED,
                op = JimiJob.OP_APPLY,
                total = total,
                done = stats.onSd,
                failed = failed,
                currentFolder = "",
                planSummary = summary,
                error = null,
                updatedAt = System.currentTimeMillis()
            )
            store.save(job)
            JimiUploadBus.notifyChanged()
            showDoneNotification(stats)        } catch (e: Exception) {
            markFailed(e.message ?: e.javaClass.simpleName)
        } catch (e: OutOfMemoryError) {
            markFailed("사진이 너무 많아 메모리가 부족했습니다. 정리안을 나눠서 적용해 주세요.")
        } finally {
            if (lock.isHeld) lock.release()
            wake = null
            running = false
            stopForegroundCompat()
            stopSelf()
            JimiUploadBus.notifyChanged()
        }
    }

    /**
     * 서버에 '적용 완료'를 알린다. 화면 없이 서비스에서 한 번만 부른다.
     * 실패해도 복사는 이미 끝났으므로 상태를 되돌리지 않고 안내 문구만 남긴다.
     */
    private fun reportComplete(sid: String?, applied: Int): String? {
        if (sid.isNullOrBlank()) return null
        if (prefs.apiToken.isBlank()) return "서버 토큰이 없어 결과를 알리지 못했습니다"
        return try {
            JimiClient(prefs.serverUrl, prefs.apiToken).complete(sid, applied)
            null
        } catch (e: Exception) {
            "서버에 결과를 알리지 못했습니다: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun markStopped(done: Int, total: Int) {
        val job = store.load().copy(
            status = UploadStatus.FAILED,
            op = JimiJob.OP_APPLY,
            total = total,
            done = done,
            currentFolder = "",
            error = "복사를 멈췄습니다. 'SD 카드에 적용'을 다시 누르면 이미 복사된 사진은 건너뛰고 나머지를 이어서 복사합니다.",
            updatedAt = System.currentTimeMillis()
        )
        store.save(job)
        JimiUploadBus.notifyChanged()
        postDoneNotification(
            baseSimpleNotification()
                .setContentTitle("SD 카드 복사 멈춤")
                .setContentText("${done} / ${total}장에서 멈췄습니다 · 'SD 카드에 적용'을 다시 누르면 이어서 복사합니다")
                .setOngoing(false)
                .setAutoCancel(true)
                .build()
        )
    }

    private fun markFailed(message: String) {
        val prev = store.load()
        val job = prev.copy(
            status = UploadStatus.FAILED,
            op = JimiJob.OP_APPLY,
            currentFolder = "",
            error = message,
            updatedAt = System.currentTimeMillis()
        )
        store.save(job)
        JimiUploadBus.notifyChanged()
        postDoneNotification(
            baseSimpleNotification()
                .setContentTitle("SD 카드 복사 중단")
                .setContentText(message)
                .setOngoing(false)
                .setAutoCancel(true)
                .build()
        )
    }

    // ------------------------------------------------------------------ 알림
    private fun publish(job: JimiJob, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastPublishAt < PUBLISH_INTERVAL_MS) return
        lastPublishAt = now
        val text = UploadProgress.copyingLabel(job.done, job.total, job.currentFolder)
        startForegroundSafe(
            text,
            UploadProgress.percent(job.done, job.total),
            determinate = job.total > 0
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
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("SD 카드로 사진 복사 중")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(openAppIntent())
            .addAction(Notification.Action.Builder(null, "멈추기", cancelIntent()).build())
        if (determinate) {
            builder.setProgress(100, percent.coerceIn(0, 100), false)
            builder.setSubText("화면을 나가도 계속 복사합니다 · $percent%")
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    /** 복사가 끝난 뒤: 앱을 열어 원본 정리를 마무리하라고 알린다. */
    private fun showDoneNotification(stats: UploadProgress.ApplyStats) {
        val body = buildString {
            append("${stats.onSd}장 SD 카드에 정리됨")
            if (stats.movedInSd > 0) append(" · 바로 옮김 ${stats.movedInSd}장")
            if (stats.toDelete > 0) append(" · 원본 ${stats.toDelete}장 정리 대기")
            else append(" · 정리할 원본 없음")
        }
        val title = if (stats.toDelete > 0) {
            "SD 카드 복사 완료! 앱을 열어 원본 정리를 마무리해 주세요"
        } else {
            "SD 카드 복사 완료!"
        }
        val bigText = if (stats.toDelete > 0) {
            "$body\n'지미' 탭 → '원본 정리(삭제 확인창)'를 누르면 폰 원본을 지웁니다."
        } else {
            "$body\n지울 원본이 없어 정리가 끝났습니다."
        }
        postDoneNotification(
            baseSimpleNotification()
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(bigText))
                .setOngoing(false)
                .setAutoCancel(true)
                .build()
        )
    }

    private fun baseSimpleNotification(): Notification.Builder =
        Notification.Builder(this, CHANNEL_DONE)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setShowWhen(true)
            .setContentIntent(openAppIntent())

    private fun postDoneNotification(n: Notification) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_DONE, n)
        } catch (e: Exception) {
            // 알림 권한이 없으면 조용히 넘어간다(복사 자체는 상태에 남아 있다).
        }
    }

    private fun openAppIntent(): PendingIntent {
        val i = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_START_TAB, MainActivity.TAB_JIMI)
        }
        return PendingIntent.getActivity(this, 20, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun cancelIntent(): PendingIntent {
        val i = Intent(this, JimiApplyService::class.java).setAction(ACTION_CANCEL)
        return PendingIntent.getService(this, 21, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(CHANNEL_ID, "SD 카드 사진 복사", NotificationManager.IMPORTANCE_LOW)
            ch.description = "지미 정리안대로 사진을 SD 카드로 정리하는 동안 진행률을 보여 줍니다."
            ch.setShowBadge(false)
            ch.enableVibration(false)
            ch.setSound(null, null)
            nm.createNotificationChannel(ch)
        }
        if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
            // 끝났다는 소식은 놓치지 않게 소리·진동이 있는 기본 중요도로 알린다.
            val done = NotificationChannel(CHANNEL_DONE, "SD 카드 정리 완료", NotificationManager.IMPORTANCE_DEFAULT)
            done.description = "SD 카드 정리가 끝났거나 멈췄을 때 알려 줍니다."
            done.setShowBadge(true)
            nm.createNotificationChannel(done)
        }
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    companion object {
        const val ACTION_START = "com.kimdongyun.jimigallery.action.APPLY_START"
        const val ACTION_CANCEL = "com.kimdongyun.jimigallery.action.APPLY_CANCEL"
        private const val CHANNEL_ID = "jimi_apply"
        private const val CHANNEL_DONE = "jimi_apply_done"
        private const val NOTIF_ONGOING = 4201
        private const val NOTIF_DONE = 4202

        /** 12GB 복사는 오래 걸린다 — 1시간 단위로 갱신하며 잡는다. */
        private const val WAKE_TIMEOUT_MS = 60L * 60L * 1000L
        private const val WAKE_RENEW_EVERY = 20
        private const val SAVE_INTERVAL_MS = 1000L
        private const val PUBLISH_INTERVAL_MS = 800L

        /** 지금 복사가 돌고 있는지. 화면·중복 시작 판단에 쓴다. */
        @Volatile
        var running: Boolean = false
            private set

        fun start(context: Context) {
            val i = Intent(context, JimiApplyService::class.java).setAction(ACTION_START)
            context.startForegroundService(i)
        }

        fun cancel(context: Context) {
            val i = Intent(context, JimiApplyService::class.java).setAction(ACTION_CANCEL)
            try {
                context.startService(i)
            } catch (e: Exception) {
                // 이미 끝났으면 무시
            }
        }
    }
}
