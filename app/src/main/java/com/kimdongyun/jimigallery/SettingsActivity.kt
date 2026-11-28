package com.kimdongyun.jimigallery

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.kimdongyun.jimigallery.core.CategoryClassifier

class SettingsActivity : Activity() {

    companion object {
        private const val REQ_TREE = 301
    }

    private lateinit var prefs: AppPrefs
    private lateinit var jobStore: JimiJobStore
    private lateinit var serverInput: EditText
    private lateinit var tokenInput: EditText
    private lateinit var categoryInput: EditText
    private lateinit var treeText: TextView
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPrefs(this)
        jobStore = JimiJobStore(this)
        setContentView(buildUi())
        fill()
    }

    private fun buildUi(): ScrollView {
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(24))
            setBackgroundColor(Palette.BG)
        }
        scroll.addView(box)

        box.addView(label("서버 주소"))
        serverInput = EditText(this).apply {
            setTextSize(17f)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.SUB_2)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(false)
            hint = AppPrefs.DEFAULT_SERVER
        }
        box.addView(serverInput, block())

        box.addView(label("API 토큰"))
        tokenInput = EditText(this).apply {
            setTextSize(16f)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.SUB_2)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(false)
            hint = "지미가 알려준 긴 비밀 코드"
        }
        box.addView(tokenInput, block())
        box.addView(hint("토큰은 이 폰에만 저장됩니다. 서버 주소와 토큰을 넣고 [저장]을 눌러 주세요."))

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(button("연결 테스트") { testConnection() }, weight())
        btnRow.addView(button("저장") { save() }, weight())
        box.addView(btnRow)

        box.addView(divider())
        box.addView(label("서버 썸네일 지우기"))
        box.addView(hint("정리가 끝났으면 서버에 올린 썸네일과 사진 정보를 지워 개인정보를 남기지 않습니다. 폰 사진은 그대로입니다."))
        box.addView(button("서버 썸네일 지우기") { confirmDeleteSession() })

        box.addView(divider())
        box.addView(label("SD 카드 폴더"))
        treeText = TextView(this).apply {
            textSize = 16f
            setTextColor(Palette.SUB)
            setPadding(0, dp(4), 0, dp(8))
        }
        box.addView(treeText)
        box.addView(button("SD 카드 폴더 고르기") { chooseSdFolder() })
        box.addView(hint("한 번만 지정하면 됩니다. 앱은 이 폴더 아래에 '가족', '세방·업무' 같은 폴더를 만들고 사진을 옮깁니다."))

        box.addView(divider())
        box.addView(label("주제 폴더 이름"))
        categoryInput = EditText(this).apply {
            setTextSize(16f)
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.SUB_2)
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(false)
        }
        box.addView(categoryInput, block())
        box.addView(hint("쉼표로 구분합니다. 예: 가족, 부동산·토지, 세방·업무, 영수증·계약서, 차량·버스, 일상, 스크린샷"))
        box.addView(button("폴더 이름 저장") {
            val list = categoryInput.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (list.isEmpty()) {
                toast("폴더 이름을 하나 이상 넣어 주세요")
            } else {
                prefs.categories = list
                toast("저장했습니다: ${list.size}개 폴더")
            }
        })

        box.addView(divider())
        box.addView(card("사진과 개인정보", "· 원본 사진은 서울 서버로 보내지 않습니다. 썸네일(긴 변 640px)과 사진 정보만 보내 지미가 분류에 씁니다.\n· 정리가 끝나면 [서버 썸네일 지우기]로 서버에서도 지웁니다.\n· 구글 드라이브 백업은 사용자가 직접 누를 때만 올라갑니다."))
        statusText = TextView(this).apply {
            textSize = 16f
            setTextColor(Palette.ACCENT)
            setPadding(0, dp(10), 0, 0)
        }
        box.addView(statusText)

        box.addView(button("닫기") { finish() })
        return scroll
    }

    private fun fill() {
        serverInput.setText(prefs.serverUrl)
        tokenInput.setText(prefs.apiToken)
        categoryInput.setText(prefs.categories.joinToString(", "))
        treeText.text = prefs.treeUri?.let { "지정됨: " + pretty(it) } ?: "아직 지정하지 않았습니다"
    }

    private fun save() {
        prefs.serverUrl = serverInput.text.toString()
        prefs.apiToken = tokenInput.text.toString()
        val list = categoryInput.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (list.isNotEmpty()) prefs.categories = list
        statusText.text = "저장했습니다 ✓"
        toast("저장했습니다")
    }

    private fun testConnection() {
        save()
        statusText.text = "서버 확인 중…"
        Thread {
            val client = JimiClient(prefs.serverUrl, prefs.apiToken)
            val health = client.health()
            val planMsg = try {
                if (prefs.apiToken.isNotBlank() && prefs.sessionId != null) {
                    val res = client.fetchPlan(prefs.sessionId!!)
                    if (res == null) "정리안: 아직 없음" else "정리안: ${res.first.items.size}장"
                } else ""
            } catch (e: Exception) {
                "정리안 확인 실패: ${e.message}"
            }
            runOnUiThread {
                statusText.text = if (health == null) {
                    "서버에 닿지 않습니다.\n주소 확인: ${prefs.serverUrl}"
                } else {
                    "서버 정상 ✓ (버전 $health)\n${prefs.serverUrl}\n$planMsg"
                }
            }
        }.start()
    }

    /** 서버에 올린 썸네일·사진 정보를 지운다(폰 사진은 그대로). */
    private fun confirmDeleteSession() {
        val sid = prefs.sessionId ?: jobStore.load().sessionId
        if (sid == null) {
            toast("지울 서버 세션이 없습니다")
            return
        }
        if (prefs.apiToken.isBlank()) {
            toast("API 토큰을 먼저 넣어 주세요")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("서버 썸네일 지우기")
            .setMessage("세션: $sid\n\n서울 서버에 올린 썸네일과 사진 정보를 지웁니다. 폰 사진은 그대로입니다.")
            .setPositiveButton("지우기") { _, _ -> deleteSession(sid) }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun deleteSession(sid: String) {
        statusText.text = "서버 썸네일을 지우는 중…"
        Thread {
            val msg = try {
                JimiClient(prefs.serverUrl, prefs.apiToken).deleteSession(sid)
                prefs.sessionId = null
                prefs.lastPlanJson = null
                jobStore.clear()
                "서버에서 세션을 지웠습니다 ✓"
            } catch (e: Exception) {
                "세션을 지우지 못했습니다: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread {
                statusText.text = msg
                toast(msg)
            }
        }.start()
    }

    private fun chooseSdFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        try {
            startActivityForResult(intent, REQ_TREE)
        } catch (e: Exception) {
            toast("폴더 선택 화면을 열 수 없습니다")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_TREE && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                prefs.treeUri = uri.toString()
                treeText.text = "지정됨: " + pretty(uri.toString())
                statusText.text = "SD 카드 폴더를 저장했습니다 ✓"
            } catch (e: Exception) {
                statusText.text = "권한 저장 실패: ${e.message}"
            }
        }
    }

    private fun pretty(tree: String): String {
        val u = Uri.parse(tree)
        val last = u.lastPathSegment ?: return tree
        return Uri.decode(last).replace("primary:", "내장 저장소/").replace(":", "/")
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 18f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Palette.TEXT)
        setPadding(0, dp(10), 0, dp(2))
    }

    private fun hint(text: String) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Palette.SUB)
        setPadding(0, dp(4), 0, dp(6))
    }

    private fun block() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun weight() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    private fun divider() = android.view.View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        setBackgroundColor(Palette.DIVIDER)
    }

    private fun card(title: String, body: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = roundedBackground(Palette.CARD, dp(16), Palette.DIVIDER)
        addView(TextView(this@SettingsActivity).apply {
            text = title
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Palette.TEXT)
        })
        addView(TextView(this@SettingsActivity).apply {
            text = body
            textSize = 15f
            setTextColor(Palette.SUB)
            setPadding(0, dp(6), 0, 0)
        })
    }

    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 17f
        isAllCaps = false
        minHeight = dp(52)
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
