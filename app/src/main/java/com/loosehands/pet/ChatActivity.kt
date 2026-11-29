package com.loosehands.pet

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast

/**
 * 펫을 톡 누르면 화면 아래에 뜨는 작은 입력창.
 * 보내면 바로 닫히고, 대답은 펫 머리 위 말풍선으로 와요.
 */
class ChatActivity : Activity() {

    private lateinit var input: EditText
    private var petId: String? = null
    private val dp by lazy { resources.displayMetrics.density }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )

        petId = intent.getStringExtra(PetService.EXTRA_PET)

        val root = FrameLayout(this).apply {
            setOnClickListener { finish() }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(0xFFFFF6E2.toInt())
                cornerRadius = 22 * dp
                setStroke((2 * dp).toInt(), PetPainter.BODY)
            }
            setPadding((14 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt(), (6 * dp).toInt())
            elevation = 8 * dp
            isClickable = true
        }

        input = EditText(this).apply {
            hint = hintFor(petId)
            background = null
            setTextColor(0xFF3B2A22.toInt())
            setHintTextColor(0xFFA08C80.toInt())
            textSize = 16f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_SEND ||
                    (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    send(text.toString())
                    true
                } else {
                    false
                }
            }
        }
        card.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val mic = iconButton(R.drawable.ic_mic, 0xFF8A6F62.toInt()) { listen() }
        card.addView(mic, LinearLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt()))

        val sendBtn = iconButton(R.drawable.ic_send, PetPainter.BODY) { send(input.text.toString()) }
        card.addView(sendBtn, LinearLayout.LayoutParams((44 * dp).toInt(), (44 * dp).toInt()))

        root.addView(
            card,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                val m = (12 * dp).toInt()
                setMargins(m, m, m, m)
            },
        )
        setContentView(root)
        input.requestFocus()
        // 펫들이 입력칸을 가리지 않게, 입력칸 윗선을 알려줘서 거기를 바닥으로 삼게 해요
        card.viewTreeObserver.addOnGlobalLayoutListener {
            val loc = IntArray(2)
            card.getLocationOnScreen(loc)
            if (card.height > 0) PetService.chatObstacleTop = loc[1]
        }
    }

    /** 펫 여러 마리 중 누구한테 말 거는지 */
    private fun hintFor(id: String?): String {
        val pets = Prefs(this).pets
        val name = (pets.firstOrNull { it.id == id } ?: pets.first()).name
        return "${name.josa("이", "")}에게 말 걸기"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        petId = intent.getStringExtra(PetService.EXTRA_PET)
        if (::input.isInitialized) input.hint = hintFor(petId)
    }

    private fun iconButton(icon: Int, tint: Int, onClick: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        setColorFilter(tint)
        background = null
        scaleType = android.widget.ImageView.ScaleType.CENTER
        setOnClickListener { onClick() }
    }

    private fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        PetService.say(this, petId, t)
        finish()
    }

    @Suppress("DEPRECATION")
    private fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "말해보세요")
        try {
            startActivityForResult(i, REQ_SPEECH)
        } catch (_: Exception) {
            Toast.makeText(this, "이 폰에선 음성 입력을 쓸 수 없어요.", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SPEECH && resultCode == RESULT_OK) {
            val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!said.isNullOrBlank()) send(said)
        }
    }

    override fun onPause() {
        super.onPause()
        if (isFinishing) PetService.chatObstacleTop = -1
    }

    override fun onStop() {
        super.onStop()
        PetService.chatObstacleTop = -1
    }

    override fun onResume() {
        super.onResume()
        // 다시 보이면 레이아웃 리스너가 윗선을 다시 알려줘요
        window.decorView.requestLayout()
    }

    override fun finish() {
        PetService.chatObstacleTop = -1
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val REQ_SPEECH = 7
    }
}
