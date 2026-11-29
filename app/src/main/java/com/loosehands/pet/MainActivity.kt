package com.loosehands.pet

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** 처음 켰을 때 보이는 설정 화면. 권한, API 키, 이름/모델/크기를 정하고 펫을 꺼내요. */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var permStatus: TextView
    private lateinit var permButton: Button
    private lateinit var keyInput: EditText
    private lateinit var nameInput: EditText
    private lateinit var modelGroup: RadioGroup
    private lateinit var sizeGroup: RadioGroup
    private lateinit var startButton: Button
    private val modelIds = ArrayList<Int>()
    private val sizeIds = ArrayList<Int>()
    private val dp by lazy { resources.displayMetrics.density }

    private val ink = 0xFF3B2A22.toInt()
    private val soft = 0xFF8A6F62.toInt()
    private val cream = 0xFFFAF8F6.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(12), px(18), px(28))
        }

        // 미리보기: 여기서도 펫이 돌아다녀요
        val preview = PreviewPetView(this, 4.5f * dp).apply {
            background = GradientDrawable().apply {
                setColor(0xFFFFF6E2.toInt())
                cornerRadius = 20 * dp
                setStroke(px(2), 0x33D97656)
            }
        }
        col.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(170)))

        col.addView(text("클로드 펫", 26f, ink, bold = true).apply { setPadding(0, px(16), 0, 0) })
        col.addView(text("앱을 나가도 화면 위를 돌아다니는 작은 친구예요. 위에서 눌러보거나 끌어볼 수도 있어요.", 14f, soft))

        // 1. 권한
        val c1 = card(col, "1. 다른 앱 위에 표시")
        permStatus = text("", 14f, soft)
        c1.addView(permStatus)
        permButton = button("권한 켜러 가기") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        c1.addView(permButton)

        // 2. API 키
        val c2 = card(col, "2. Claude API 키")
        c2.addView(text("console.anthropic.com 에서 만든 키를 넣어주세요. 이 폰 안에만 저장돼요.", 13f, soft))
        keyInput = EditText(this).apply {
            hint = "sk-ant-..."
            setText(prefs.apiKey)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
        }
        c2.addView(keyInput)

        // 3. 펫 설정
        val c3 = card(col, "3. 펫 설정")
        c3.addView(text("이름", 13f, soft))
        nameInput = EditText(this).apply {
            setText(prefs.petName)
            isSingleLine = true
        }
        c3.addView(nameInput)

        c3.addView(text("대화할 모델", 13f, soft).apply { setPadding(0, px(10), 0, 0) })
        modelGroup = RadioGroup(this)
        for (m in Prefs.MODELS) {
            modelGroup.addView(RadioButton(this).apply {
                id = View.generateViewId().also { modelIds.add(it) }
                text = m.second
                setTextColor(ink)
                isChecked = prefs.model == m.first
            })
        }
        if (modelGroup.checkedRadioButtonId == -1) modelGroup.check(modelIds[0])
        c3.addView(modelGroup)

        c3.addView(text("크기", 13f, soft).apply { setPadding(0, px(10), 0, 0) })
        sizeGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        for (s in Prefs.SIZES) {
            sizeGroup.addView(RadioButton(this).apply {
                id = View.generateViewId().also { sizeIds.add(it) }
                text = s.second
                setTextColor(ink)
                isChecked = prefs.sizeDp == s.first
            })
        }
        if (sizeGroup.checkedRadioButtonId == -1) sizeGroup.check(sizeIds[1])
        c3.addView(sizeGroup)

        // 꺼내기 / 집어넣기
        startButton = button("") { toggle() }.apply {
            textSize = 17f
            setPadding(0, px(14), 0, px(14))
        }
        col.addView(startButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(18)
        })

        col.addView(text(
            "펫을 톡 누르면 말을 걸 수 있어요. 꾹 누르거나 끌면 집어서 옮길 수 있어요. " +
                "\"화면 안 보이니까 좀만 옆으로 가봐\"처럼 말하면 알아서 비켜줘요.",
            13f, soft,
        ).apply { setPadding(0, px(12), 0, 0) })

        val scroll = ScrollView(this).apply {
            setBackgroundColor(cream)
            addView(col)
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        save()
    }

    private fun refresh() {
        val ok = Settings.canDrawOverlays(this)
        permStatus.text = if (ok) "켜져 있어요. 준비 완료!" else "아직 꺼져 있어요. 이게 있어야 펫이 다른 앱 위에 나타나요."
        permButton.visibility = if (ok) View.GONE else View.VISIBLE
        startButton.text = if (PetService.isRunning) "펫 집어넣기" else "펫 꺼내기"
    }

    private fun save() {
        prefs.apiKey = keyInput.text.toString()
        prefs.petName = nameInput.text.toString()
        val mi = modelIds.indexOf(modelGroup.checkedRadioButtonId)
        if (mi in Prefs.MODELS.indices) prefs.model = Prefs.MODELS[mi].first
        val si = sizeIds.indexOf(sizeGroup.checkedRadioButtonId)
        if (si in Prefs.SIZES.indices) prefs.sizeDp = Prefs.SIZES[si].first
    }

    private fun toggle() {
        save()
        if (PetService.isRunning) {
            PetService.stop(this)
            startButton.postDelayed({ refresh() }, 300)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "먼저 '다른 앱 위에 표시' 권한을 켜주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (prefs.apiKey.isBlank()) {
            Toast.makeText(this, "API 키가 없으면 대화는 못 하지만, 돌아다니는 건 할 수 있어요.", Toast.LENGTH_LONG).show()
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        PetService.start(this)
        startButton.postDelayed({ refresh() }, 300)
        // 홈 화면으로 나가서 펫이 노는 걸 바로 볼 수 있게 해요
        startButton.postDelayed({ moveTaskToBack(true) }, 450)
    }

    // ── 작은 UI 도우미들 ─────────────────────────────────

    private fun px(v: Int) = (v * dp).toInt()

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(2 * dp, 1f)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(0xFFFFFFFF.toInt())
        background = GradientDrawable().apply {
            setColor(PetPainter.BODY)
            cornerRadius = 14 * dp
        }
        setOnClickListener { onClick() }
    }

    private fun card(parent: LinearLayout, title: String): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(14), px(16), px(14))
            background = GradientDrawable().apply {
                setColor(0xFFFFFFFF.toInt())
                cornerRadius = 16 * dp
                setStroke(px(1), 0x22000000)
            }
            gravity = Gravity.START
        }
        c.addView(text(title, 16f, ink, bold = true).apply { setPadding(0, 0, 0, px(6)) })
        parent.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(14)
        })
        return c
    }
}
