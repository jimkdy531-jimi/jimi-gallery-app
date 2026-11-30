package com.kimdongyun.jimigallery

import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import com.kimdongyun.jimigallery.core.TrashPolicy

/**
 * 안드로이드 11(API 30)+ 의 **폰 공용 휴지통** 연결 — v2.2.2.
 *
 * 지미 갤러리에서 사진을 지우면 앱 안 목록에서만 감추던(v2.2.1 이하) 방식 대신,
 * 시스템 확인창(`MediaStore.createTrashRequest`)을 띄워 폰의 공용 휴지통으로 옮긴다.
 * - 옮기면 지미 갤러리·삼성 갤러리 모두에서 즉시 빠진다.
 * - 삼성 갤러리의 휴지통과 같은 곳이라, 어느 쪽에서 지우든 한 곳에서 복원·영구 삭제한다.
 * - 30일이 지나면 폰(시스템)이 자동으로 지운다.
 *
 * 안드로이드 10 이하에는 이 API 가 없어 [canUse] 가 false 이고, 그때는 앱 안 휴지통
 * (`TrashLog`)으로 되돌아간다.
 */
object SystemTrash {

    /**
     * 기기와 상관없이 경로를 강제하는 스위치(테스트용). null 이면 기기 버전을 따른다.
     * true 로 두면 예전 앱 휴지통 경로를 그대로 쓴다.
     */
    @Volatile
    internal var forceLegacy: Boolean? = null

    /** 테스트에서 실제 시스템 확인창 대신 가로채는 자리. null 이면 실제 API 를 부른다. */
    @Volatile
    internal var launcher: ((ComponentActivity, List<Uri>, Boolean, Int) -> Boolean)? = null

    /** 이 기기에서 공용 휴지통을 쓸 수 있는가. */
    fun canUse(): Boolean {
        forceLegacy?.let { return !it }
        return Build.VERSION.SDK_INT >= 30 // = TrashPolicy.SYSTEM_TRASH_FROM_SDK
    }

    /**
     * 공용 휴지통 확인창을 띄운다.
     * @param trash true 면 휴지통으로 옮기기, false 면 휴지통에서 복원하기.
     * @return 확인창을 띄웠으면 true. (API 가 없거나 띄우지 못하면 false → 호출한 쪽이 예전 방식으로.)
     */
    fun open(activity: ComponentActivity, uris: List<Uri>, trash: Boolean, requestCode: Int): Boolean {
        launcher?.let { return it(activity, uris, trash, requestCode) }
        if (uris.isEmpty() || uris.size > TrashPolicy.MAX_REQUEST_URIS) return false
        // API 30(안드로이드 11)부터 있는 API 다. 아래 검사는 lint 가 버전 보호로 인정하는 형태로 둔다.
        if (Build.VERSION.SDK_INT < 30) return false
        return try {
            val request = MediaStore.createTrashRequest(activity.contentResolver, uris, trash)
            activity.startIntentSenderForResult(request.intentSender, requestCode, null, 0, 0, 0)
            true
        } catch (e: Exception) {
            // 제조사·정책에 따라 확인창을 열 수 없는 기기가 있다 — 그때는 예전 방식으로 이어 간다.
            false
        }
    }

    /** 테스트가 남긴 스위치를 지운다. */
    internal fun reset() {
        forceLegacy = null
        launcher = null
    }
}
