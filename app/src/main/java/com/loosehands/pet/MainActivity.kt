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
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.loosehands.pet.engine.PetPalette

/** 처음 켰을 때 보이는 설정 화면. 권한, API 키, 펫들(이름/색), 모델/크기를 정하고 펫을 꺼내요. */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var permStatus: TextView
    private lateinit var permButton: Button
    private lateinit var keyInput: EditText
    private lateinit var modelGroup: RadioGroup
    private lateinit var sizeGroup: RadioGroup
    private lateinit var startButton: Button
    private lateinit var preview: PreviewPetView
    private lateinit var ballSwitch: android.widget.Switch
    private lateinit var menuSwitch: android.widget.Switch
    private lateinit var cinemaSwitch: android.widget.Switch
    /** 화면을 다시 맞추는 중엔 스위치 리스너가 반응하지 않게 */
    private var syncing = false
    private lateinit var petsBox: LinearLayout
    private lateinit var addButton: Button
    private val modelIds = ArrayList<Int>()
    private val sizeIds = ArrayList<Int>()
    private val specs = ArrayList<PetSpec>()
    private val dp by lazy { resources.displayMetrics.density }

    private val ink = 0xFF3B2A22.toInt()
    private val soft = 0xFF8A6F62.toInt()
    private val cream = 0xFFFAF8F6.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        specs.addAll(prefs.pets)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(12), px(18), px(28))
        }

        // 미리보기: 여기서도 펫들이 돌아다니고 서로 놀아요
        preview = PreviewPetView(this, 4.5f * dp).apply {
            background = GradientDrawable().apply {
                setColor(0xFFFFF6E2.toInt())
                cornerRadius = 20 * dp
                setStroke(px(2), 0x33D97656)
            }
        }
        preview.setPets(specs)
        preview.setBallOut(prefs.ballOut)
        col.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(190)))

        col.addView(text("클로드 펫", 26f, ink, bold = true).apply { setPadding(0, px(16), 0, 0) })
        col.addView(text("앱을 나가도 화면 위를 돌아다니는 작은 친구들이에요. 위에서 눌러보고 끌어볼 수도 있어요.", 14f, soft))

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
        c2.addView(text("console.anthropic.com 에서 만든 키를 넣어주세요. 이 폰 안에만 저장돼요. 키가 없어도 돌아다니고 노는 건 다 돼요.", 13f, soft))
        keyInput = EditText(this).apply {
            hint = "sk-ant-..."
            setText(prefs.apiKey)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
        }
        c2.addView(keyInput)

        // 3. 펫들
        val c3 = card(col, "3. 펫들")
        c3.addView(text("최대 ${Prefs.MAX_PETS}마리까지 같이 살 수 있어요. 친구끼리 알아서 인사하고, 술래잡기도 하고, 탑도 쌓아요.", 13f, soft))
        petsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c3.addView(petsBox)
        addButton = outlineButton("+ 펫 추가하기") { addPet() }
        c3.addView(addButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(10)
        })
        renderPets()

        // 4. 장난감
        val c5 = card(col, "4. 장난감")
        c5.addView(text("공을 잡아서 휙 던지면 펫들이 우르르 쫓아가서 차거나 머리에 이고 가져와요. 톡 누르면 통 튀어요. 알림의 '공 던지기'나 \"공놀이 하자\"라고 말해도 돼요.", 13f, soft))
        ballSwitch = android.widget.Switch(this).apply {
            text = "화면에 공 꺼내두기"
            setTextColor(ink)
            isChecked = prefs.ballOut
            setPadding(0, px(8), 0, 0)
            setOnCheckedChangeListener { _, on ->
                if (syncing) return@setOnCheckedChangeListener
                prefs.ballOut = on
                preview.setBallOut(on)
                PetService.reload(this@MainActivity)
            }
        }
        c5.addView(ballSwitch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        c5.addView(outlineButton("공 던지기") {
            if (!prefs.ballOut) ballSwitch.isChecked = true
            preview.throwBall()
            PetService.throwBall(this)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(8)
        })

        // 5. 화면 메뉴와 영화관
        val c6 = card(col, "5. 화면 메뉴와 영화관")
        c6.addView(text("화면 가장자리의 작은 동그라미를 누르면 공 꺼내기, 영화관 모드 같은 걸 바로 할 수 있어요. 잡고 끌면 위치를 옮길 수 있어요.", 13f, soft))
        menuSwitch = android.widget.Switch(this).apply {
            text = "작은 메뉴 버튼 띄우기"
            setTextColor(ink)
            isChecked = prefs.menuButton
            setPadding(0, px(8), 0, 0)
            setOnCheckedChangeListener { _, on ->
                if (syncing) return@setOnCheckedChangeListener
                prefs.menuButton = on
                PetService.reload(this@MainActivity)
            }
        }
        c6.addView(menuSwitch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        c6.addView(text("영화관 모드를 켜면 펫들이 바닥 가운데 나란히 앉아서 뒤돌아 화면을 같이 봐요. 영상 볼 때 좋아요. 그동안 펫은 살짝 투명해지고 터치가 통과돼서 영상 조작을 안 막아요.", 13f, soft).apply {
            setPadding(0, px(12), 0, 0)
        })
        cinemaSwitch = android.widget.Switch(this).apply {
            text = "영화관 모드"
            setTextColor(ink)
            isChecked = prefs.cinema
            setPadding(0, px(8), 0, 0)
            setOnCheckedChangeListener { _, on ->
                if (syncing) return@setOnCheckedChangeListener
                PetService.setCinema(this@MainActivity, on)
            }
        }
        c6.addView(cinemaSwitch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // 6. 대화와 크기
        val c4 = card(col, "6. 대화 모델과 크기")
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
        c4.addView(modelGroup)
        c4.addView(text("크기", 13f, soft).apply { setPadding(0, px(10), 0, 0) })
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
        c4.addView(sizeGroup)

        // 꺼내기 / 집어넣기
        startButton = button("") { toggle() }.apply {
            textSize = 17f
            setPadding(0, px(14), 0, px(14))
        }
        col.addView(startButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(18)
        })

        col.addView(text(
            "펫을 톡 누르면 말을 걸 수 있어요. 잡고 움직이면 바로 집어서 옮길 수 있어요. " +
                "\"화면 안 보이니까 좀만 옆으로 가봐\", \"모모랑 술래잡기 해\", \"다들 모여\"처럼 말해보세요.",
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
        PetService.reload(this)
    }

    private fun refresh() {
        val ok = Settings.canDrawOverlays(this)
        permStatus.text = if (ok) "켜져 있어요. 준비 완료!" else "아직 꺼져 있어요. 이게 있어야 펫이 다른 앱 위에 나타나요."
        permButton.visibility = if (ok) View.GONE else View.VISIBLE
        startButton.text = if (PetService.isRunning) "펫 집어넣기" else "펫 꺼내기"
        // 화면 메뉴에서 바꾼 것도 맞춰요
        syncing = true
        ballSwitch.isChecked = prefs.ballOut
        menuSwitch.isChecked = prefs.menuButton
        cinemaSwitch.isChecked = prefs.cinema
        syncing = false
        preview.setBallOut(prefs.ballOut)
    }

    private fun save() {
        prefs.apiKey = keyInput.text.toString()
        prefs.pets = specs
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
            Toast.makeText(this, "API 키가 없으면 대화는 못 하지만, 돌아다니고 노는 건 할 수 있어요.", Toast.LENGTH_LONG).show()
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        PetService.start(this)
        startButton.postDelayed({ refresh() }, 300)
        // 홈 화면으로 나가서 펫들이 노는 걸 바로 볼 수 있게 해요
        startButton.postDelayed({ moveTaskToBack(true) }, 450)
    }

    // ── 펫 목록 ─────────────────────────────────────────

    private fun addPet() {
        if (specs.size >= Prefs.MAX_PETS) return
        val usedNames = specs.map { it.name }.toSet()
        val usedColors = specs.map { it.color }.toSet()
        val name = Prefs.NAME_IDEAS.firstOrNull { it !in usedNames } ?: "펫${specs.size + 1}"
        val color = PetPalette.PRESETS.map { it.second }.firstOrNull { it !in usedColors } ?: PetPalette.ORIGINAL
        specs.add(PetSpec("p" + System.currentTimeMillis(), name, color))
        changed()
        renderPets()
    }

    private fun changed() {
        preview.setPets(specs)
    }

    private fun renderPets() {
        petsBox.removeAllViews()
        for (i in specs.indices) petsBox.addView(petRow(i))
        addButton.isEnabled = specs.size < Prefs.MAX_PETS
        addButton.alpha = if (addButton.isEnabled) 1f else 0.4f
    }

    private fun petRow(index: Int): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), px(10), px(12), px(10))
            background = GradientDrawable().apply {
                setColor(0xFFFFFBF4.toInt())
                cornerRadius = 14 * dp
                setStroke(px(1), 0x1F000000)
            }
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(10)
        }
        box.layoutParams = lp

        // 그림 + 이름 + 빼기
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val swatch = PetSwatchView(this).apply { color = specs[index].color }
        top.addView(swatch, LinearLayout.LayoutParams(px(52), px(38)))
        val nameInput = EditText(this).apply {
            setText(specs[index].name)
            isSingleLine = true
            hint = "이름"
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val id = specs.getOrNull(index)?.id ?: return
                    val i = specs.indexOfFirst { it.id == id }
                    if (i >= 0) specs[i] = specs[i].copy(name = s?.toString()?.trim().orEmpty())
                    changed()
                }
            })
        }
        top.addView(nameInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (specs.size > 1) {
            top.addView(TextView(this).apply {
                text = "빼기"
                setTextColor(soft)
                textSize = 14f
                setPadding(px(10), px(8), px(4), px(8))
                setOnClickListener {
                    specs.removeAt(index)
                    changed()
                    renderPets()
                }
            })
        }
        box.addView(top)

        // 기본 색 고르기
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, px(6), 0, px(2))
        }
        val hue = SeekBar(this)
        fun pick(color: Int) {
            specs[index] = specs[index].copy(color = color)
            swatch.color = color
            for (k in 0 until chips.childCount) chips.getChildAt(k).isSelected = PetPalette.PRESETS[k].second == color
            for (k in 0 until chips.childCount) (chips.getChildAt(k).background as GradientDrawable).setStroke(
                px(if (chips.getChildAt(k).isSelected) 3 else 1),
                if (chips.getChildAt(k).isSelected) ink else 0x33000000,
            )
            changed()
        }
        for ((_, c) in PetPalette.PRESETS) {
            val chip = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(px(if (specs[index].color == c) 3 else 1), if (specs[index].color == c) ink else 0x33000000)
                }
                isSelected = specs[index].color == c
                setOnClickListener {
                    pick(c)
                    hue.progress = PetPalette.hueOf(c).toInt()
                }
            }
            chips.addView(chip, LinearLayout.LayoutParams(px(30), px(30)).apply { rightMargin = px(8) })
        }
        box.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        })

        // 직접 고르기(무지개 슬라이더)
        box.addView(text("직접 고르기", 12f, soft).apply { setPadding(0, px(6), 0, 0) })
        hue.max = 359
        hue.progress = PetPalette.hueOf(specs[index].color).toInt()
        hue.progressDrawable = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            IntArray(7) { PetPalette.fromHue(it * 60f) },
        ).apply { cornerRadius = 6 * dp }
        hue.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) pick(PetPalette.fromHue(p.toFloat()))
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        box.addView(hue, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(28)))
        return box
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

    private fun outlineButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(PetPainter.BODY)
        background = GradientDrawable().apply {
            setColor(0x00000000)
            cornerRadius = 14 * dp
            setStroke(px(2), PetPainter.BODY)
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
