package com.loosehands.pet

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import com.loosehands.pet.engine.PetEngine
import com.loosehands.pet.engine.PetPalette
import com.loosehands.pet.engine.PetWorld
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 앱을 나가도 펫들이 화면에 남아 있게 해주는 포그라운드 서비스.
 * 펫마다 "다른 앱 위에 표시" 창 두 개(펫, 말풍선)를 띄우고, 매 프레임 세상(PetWorld)을 돌려요.
 */
class PetService : Service() {

    companion object {
        const val ACTION_START = "com.loosehands.pet.START"
        const val ACTION_STOP = "com.loosehands.pet.STOP"
        const val ACTION_SAY = "com.loosehands.pet.SAY"
        const val ACTION_RELOAD = "com.loosehands.pet.RELOAD"
        const val EXTRA_TEXT = "text"
        const val EXTRA_PET = "pet"
        private const val CHANNEL = "pet"
        private const val NOTI_ID = 1
        /** 들고 있거나 떨어질 때 창 크기(칸). 대롱대롱 기울어진 모습까지 들어가는 크기 */
        private const val AIR_SIZE = 19f
        /** 효과(하트, Z…) 창 투명도. 0.8 이하여야 아래 앱으로 터치가 통과돼요(안드로이드 12+) */
        private const val FX_ALPHA = 0.75f
        /** 다른 앱에서 타이핑 중일 때 펫 투명도. 두 마리가 겹쳐도 터치가 통과되게 낮게 */
        private const val PASS_ALPHA = 0.5f

        @Volatile
        var isRunning = false
            private set

        /** 펫과 대화하는 입력창 윗선(화면 y). 창이 없으면 -1. 대화창이 직접 알려줘요. */
        @Volatile
        var chatObstacleTop = -1

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, PetService::class.java).setAction(ACTION_START))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, PetService::class.java).setAction(ACTION_STOP))
        }

        /** 설정이 바뀌었을 때(펫 추가/삭제, 이름/색/크기) */
        fun reload(ctx: Context) {
            if (isRunning) ctx.startService(Intent(ctx, PetService::class.java).setAction(ACTION_RELOAD))
        }

        fun say(ctx: Context, petId: String?, text: String) {
            val i = Intent(ctx, PetService::class.java).setAction(ACTION_SAY).putExtra(EXTRA_TEXT, text).putExtra(EXTRA_PET, petId)
            if (isRunning) ctx.startService(i) else ctx.startForegroundService(i)
        }
    }

    /** 펫 한 마리에 딸린 것들 */
    private inner class Slot(var spec: PetSpec) {
        val engine = PetEngine().apply {
            unit = u
            name = spec.name
        }
        var palette = PetPalette(spec.color)
        val view = PetView(this@PetService, engine, palette)
        val params = overlayParams(1, 1)
        val bubble = BubbleView(this@PetService).apply { setPalette(palette) }
        val bubbleParams = overlayParams(1, 1)
        var bubbleAdded = false
        var bubbleHideAt = Float.MAX_VALUE
        val chat = ClaudeChat(prefs)
        var seq = 0
        /** 손가락이 펫에 닿아 있음 */
        var pressed = false
        /** 들기/떨어지기용 큰 창 상태 */
        var big = false
        /** 창을 줄여도 될 만큼 작아진 게 언제부터였는지(초). 아니면 -1 */
        var shrinkSince = -1f

        fun update(sp: PetSpec) {
            spec = sp
            engine.name = sp.name
            if (palette.body != sp.color) {
                palette = PetPalette(sp.color)
                view.palette = palette
                bubble.setPalette(palette)
            }
        }
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private val world = PetWorld()
    private val slots = LinkedHashMap<String, Slot>()

    private var dp = 1f
    private var u = 12f
    private var screenW = 1080
    private var statusTop = 0
    private var topF = 0f
    /** 키보드가 없을 때의 바닥 */
    private var normalFloor = 0f
    /** 지금 바닥(키보드가 올라오면 부드럽게 따라 올라가요) */
    private var floorNow = 0f
    /** 다른 앱 키보드 윗선(화면 y). 없으면 -1 */
    private var imeTop = -1
    private var passThrough = false
    private var passThroughWait = 0f
    private var probe: View? = null
    private var lastFrame = 0L
    private var screenOn = true
    private var frameScheduled = false

    private val frameCallback = Choreographer.FrameCallback { t -> onFrame(t) }

    // ── 수명주기 ────────────────────────────────────────

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        prefs = Prefs(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        dp = resources.displayMetrics.density
        startInForeground()

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        u = prefs.sizeDp * dp
        updateScreen()
        syncPets()
        addEffects()
        addImeProbe()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })
        scheduleFrame()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> reload()
            ACTION_SAY -> intent.getStringExtra(EXTRA_TEXT)?.let {
                if (it.isNotBlank()) handleSay(intent.getStringExtra(EXTRA_PET), it.trim())
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        frameScheduled = false
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        for (slot in slots.values) removeSlotWindows(slot)
        slots.clear()
        probe?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        probe = null
        effects?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        effects = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateScreen()
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    lastFrame = 0L
                    scheduleFrame()
                }
            }
        }
    }

    // ── 알림 ────────────────────────────────────────────

    private fun buildNotification(): Notification {
        val specs = Prefs(this).pets
        val chatIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, ChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_PET, specs.first().id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, PetService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (specs.size == 1) "${specs[0].name.josa("이", "가")} 화면에서 놀고 있어요"
        else "펫 ${specs.size}마리가 화면에서 놀고 있어요"
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pet)
            .setContentTitle(title)
            .setContentText("눌러서 말 걸기")
            .setContentIntent(chatIntent)
            .addAction(Notification.Action.Builder(null, "집어넣기", stopIntent).build())
            .setOngoing(true)
            .build()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "펫이 화면에 있을 때", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTI_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTI_ID, n)
        }
    }

    // ── 펫들 ────────────────────────────────────────────

    private fun reload() {
        val newU = prefs.sizeDp * dp
        if (newU != u) {
            // 크기가 바뀌면 창을 다 새로 만들어요
            for (slot in slots.values) {
                removeSlotWindows(slot)
                world.remove(slot.engine)
            }
            slots.clear()
            u = newU
            updateScreen()
        }
        syncPets()
        getSystemService(NotificationManager::class.java).notify(NOTI_ID, buildNotification())
    }

    private fun syncPets() {
        val specs = prefs.pets
        val ids = specs.map { it.id }.toSet()
        for (id in slots.keys.filter { it !in ids }) {
            val slot = slots.remove(id) ?: continue
            removeSlotWindows(slot)
            world.remove(slot.engine)
        }
        for (sp in specs) {
            val existing = slots[sp.id]
            if (existing != null) {
                existing.update(sp)
                continue
            }
            val slot = Slot(sp)
            world.add(slot.engine)
            addSlotWindows(slot)
            slots[sp.id] = slot
        }
    }

    // ── 창 ──────────────────────────────────────────────

    private fun overlayParams(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addSlotWindows(slot: Slot) {
        placePetWindow(slot, force = true)
        if (passThrough) {
            slot.params.flags = slot.params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            slot.params.alpha = PASS_ALPHA
        }
        val gesture = PetGesture(slot.engine, onPress = { slot.pressed = it }) { openChat(slot.spec.id) }
        slot.view.setOnTouchListener { _, e -> gesture.onTouch(e.actionMasked, e.rawX, e.rawY, e.eventTime) }
        wm.addView(slot.view, slot.params)
        slot.bubble.setOnClickListener { hideBubble(slot) }
    }

    private fun removeSlotWindows(slot: Slot) {
        try { wm.removeView(slot.view) } catch (_: Exception) {}
        hideBubble(slot)
    }

    private fun updateScreen() {
        val top: Int
        val bottomInset: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val m = wm.currentWindowMetrics
            screenW = m.bounds.width()
            val h = m.bounds.height()
            val ins = m.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout(),
            )
            val st = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())
            top = st.top
            bottomInset = ins.bottom
            normalFloor = (h - bottomInset).toFloat() - 6 * dp
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            screenW = dm.widthPixels
            top = dimen("status_bar_height")
            bottomInset = dimen("navigation_bar_height")
            normalFloor = (dm.heightPixels - bottomInset).toFloat() - 6 * dp
        }
        statusTop = top
        topF = top + 8 * dp
        floorNow = targetFloor()
        world.setScreen(screenW.toFloat(), topF, floorNow)
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun dimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private val bb = FloatArray(4)

    /**
     * 펫 창을 펫 모양에 맞는 크기로 놓아요. 창 안은 전부 터치를 가져가니까 창이 작을수록
     * 펫 주변을 눌러도 아래 앱이 제대로 받아요.
     *
     * 창 크기를 바꾸면 안드로이드가 새 크기로 다시 그릴 때까지 창을 붙잡아둬서, 그동안 펫이 멈춰 보여요.
     * 그래서 크기는 펫이 가만히 있을 때 바꾸고, 빠르게 움직이는 동안엔 위치만 옮겨요.
     *  - 손가락이 닿는 순간(아직 안 움직일 때) 들기용 큰 정사각형으로 미리 바꿔두고
     *  - 들고 다니거나 떨어지는 동안엔 크기는 그대로, 위치만 따라가요
     *  - 평소엔 커질 땐 바로(한 칸 여유), 작아지는 건 0.8초 동안 계속 작을 때만
     */
    private fun placePetWindow(slot: Slot, force: Boolean = false) {
        val e = slot.engine
        val p = slot.params
        val maxBottom = floorNow + 1.2f * u
        val q = u.coerceAtLeast(1f)
        e.bounds(bb)
        val pad = 0.6f * u
        val l = bb[0] - pad
        val t = bb[1] - pad
        val r = bb[2] + pad
        // 창이 바닥선 아래(키보드, 내비게이션 바)로는 내려가지 않게 해요
        val b = minOf(bb[3] + pad, maxBottom).coerceAtLeast(t + 1f)
        val tw = (ceil((r - l) / q) * q).roundToInt()
        val th = (ceil((b - t) / q) * q).roundToInt()
        var w = p.width
        var h = p.height

        if (e.isAirborne || slot.pressed) {
            val air = (AIR_SIZE * u).roundToInt()
            w = maxOf(w, air, tw)
            h = maxOf(h, air, th)
            slot.big = true
            slot.shrinkSince = -1f
        } else if (force) {
            w = tw
            h = th
            slot.shrinkSince = -1f
        } else {
            if (slot.big) {
                // 방금 착지했어요. 줄이는 건 조금 가만히 있은 다음에
                slot.big = false
                slot.shrinkSince = world.time
            }
            // 커져야 하면 바로, 한 칸 여유 있게
            if (tw > w) w = (tw + q).roundToInt()
            if (th > h) h = (th + q).roundToInt()
            // 줄어드는 건 0.8초 동안 계속 작을 때만
            val canShrink = tw < w - 2.5f * q || th < h - 2.5f * q
            if (canShrink) {
                if (slot.shrinkSince < 0f) slot.shrinkSince = world.time
                if (world.time - slot.shrinkSince > 0.8f) {
                    w = (tw + q).roundToInt()
                    h = (th + q).roundToInt()
                    slot.shrinkSince = -1f
                }
            } else {
                slot.shrinkSince = -1f
            }
        }
        // 펫이 창 가운데 오게(바닥 아래로는 안 내려가게) 놓아요
        val wx = ((l + r) / 2f - w / 2f).roundToInt()
        val wy = minOf((t + b) / 2f - h / 2f, maxBottom - h).roundToInt()
        if (force || wx != p.x || wy != p.y || w != p.width || h != p.height) {
            p.x = wx
            p.y = wy
            p.width = w
            p.height = h
            if (!force) wm.updateViewLayout(slot.view, p)
        }
    }

    // ── 효과 창 ─────────────────────────────────────────

    /** 하트, Z, 별 같은 효과는 화면 전체를 덮는 터치 통과 창 하나에 몰아서 그려요 */
    private inner class EffectsView : View(this@PetService) {
        override fun onDraw(canvas: android.graphics.Canvas) {
            for (slot in slots.values) PetPainter.drawParticles(canvas, slot.engine, 0f, 0f)
        }
    }

    private var effects: EffectsView? = null
    private val effectsParams by lazy {
        overlayParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT).apply {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            alpha = FX_ALPHA
        }
    }
    private var effectsDirty = false

    private fun addEffects() {
        val v = EffectsView()
        try {
            wm.addView(v, effectsParams)
            effects = v
        } catch (_: Exception) {
        }
    }

    // ── 프레임 ──────────────────────────────────────────

    private fun scheduleFrame() {
        if (frameScheduled || !isRunning) return
        frameScheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun onFrame(t: Long) {
        frameScheduled = false
        if (!isRunning || slots.isEmpty()) return
        val dt = if (lastFrame == 0L) 1f / 60f else (t - lastFrame) / 1e9f
        lastFrame = t
        followKeyboard(dt)
        world.update(dt)
        // 효과는 있을 때만 다시 그려요(마지막 한 번은 지우려고 더 그려요)
        val anyFx = slots.values.any { it.engine.particles.isNotEmpty() }
        if (anyFx || effectsDirty) effects?.invalidate()
        effectsDirty = anyFx
        for (slot in slots.values) {
            placePetWindow(slot)
            slot.view.invalidate()
            if (slot.bubbleAdded) {
                slot.bubble.tick(dt)
                positionBubble(slot)
                if (!slot.bubble.thinking && !slot.bubble.isTyping && world.time > slot.bubbleHideAt) hideBubble(slot)
            }
        }
        if (screenOn) scheduleFrame()
    }

    // ── 키보드 ──────────────────────────────────────────

    /**
     * 키보드가 어디까지 올라왔는지 알아내는 투명한 1px 창.
     * 화면 높이만큼 길게 띄워두면, 키보드가 올라올 때 시스템이 이 창에 키보드 영역(insets)을 알려주거나
     * 창 높이를 줄여요. 그걸로 키보드 윗선을 계산해요. 터치는 전부 통과해요.
     */
    private fun addImeProbe() {
        val v = View(this)
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        // NOT_FOCUSABLE만 있으면 "키보드랑 상관없는 창"이라 키보드 위로 올라가고 키보드 정보도 못 받아요.
        // ALT_FOCUSABLE_IM을 같이 주면 "키보드를 쓰는 창"으로 취급돼서, 키보드가 이 창(과 펫들) 위에 그려지고
        // 키보드 영역도 알려줘요. 안드로이드 11 이하에선 앱 입력에 영향을 줄 수 있어서 12부터만 써요.
        if (Build.VERSION.SDK_INT >= 31) flags = flags or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
        val lp = WindowManager.LayoutParams(
            1, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            alpha = 0f
        }
        v.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val visible = insets.isVisible(WindowInsets.Type.ime())
                val bottom = insets.getInsets(WindowInsets.Type.ime()).bottom
                imeTop = if (visible && bottom > 0) windowBottom(view) - bottom else -1
            }
            insets
        }
        v.viewTreeObserver.addOnGlobalLayoutListener {
            // 옛날 방식: 키보드 때문에 창이 짧아졌으면 그 아랫선이 키보드 윗선이에요
            if (Build.VERSION.SDK_INT < 30) {
                val b = windowBottom(v)
                imeTop = if (b < normalFloor - 80 * dp) b else -1
            }
        }
        try {
            wm.addView(v, lp)
            probe = v
        } catch (_: Exception) {
        }
    }

    private fun windowBottom(v: View): Int {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return loc[1] + v.height
    }

    /** 다른 앱 키보드 윗선(감지용 창이 알려줘요) */
    private fun keyboardTop(): Int = imeTop

    private fun targetFloor(): Float {
        var f = normalFloor
        val chat = chatObstacleTop
        if (chat > 0) f = minOf(f, chat - 2 * dp)
        val kb = keyboardTop()
        if (kb > 0) f = minOf(f, kb - 2 * dp)
        // 키보드가 아무리 커도 펫이 지낼 공간은 남겨둬요
        return f.coerceAtLeast(topF + 30 * u)
    }

    /** 키보드가 올라오고 내려갈 때 바닥을 부드럽게 따라 움직이고, 타이핑을 방해하지 않게 해요 */
    private fun followKeyboard(dt: Float) {
        val target = targetFloor()
        if (kotlin.math.abs(target - floorNow) > 0.5f) {
            floorNow += (target - floorNow) * kotlin.math.min(1f, dt * 12f)
            if (kotlin.math.abs(target - floorNow) <= 0.5f) floorNow = target
            world.setScreen(screenW.toFloat(), topF, floorNow)
        }
        // 다른 앱에서 타이핑 중이면 펫을 살짝 투명하게 하고 터치는 통과시켜요
        val typingElsewhere = keyboardTop() > 0 && chatObstacleTop < 0
        // 키보드가 올라오고 내려가는 중엔 잠깐 기다렸다가 바꿔요(깜빡임 방지)
        passThroughWait = if (typingElsewhere != passThrough) passThroughWait + dt else 0f
        if (passThroughWait > 0.25f) {
            passThroughWait = 0f
            passThrough = typingElsewhere
            for (slot in slots.values) {
                applyPassThrough(slot.params, slot.view)
                if (slot.bubbleAdded) applyPassThrough(slot.bubbleParams, slot.bubble)
            }
            // 타이핑 중엔 효과 창을 숨겨요(투명한 창이 겹치면 터치가 막힐 수 있어서)
            effects?.let {
                effectsParams.alpha = if (passThrough) 0f else FX_ALPHA
                try { wm.updateViewLayout(it, effectsParams) } catch (_: Exception) {}
            }
        }
    }

    private fun applyPassThrough(p: WindowManager.LayoutParams, v: View) {
        p.flags = if (passThrough) p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        // 안드로이드 12부터는 0.8보다 진한 창은 터치를 통과시켜주지 않아서 살짝 투명하게 해요
        p.alpha = if (passThrough) PASS_ALPHA else 1f
        try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
    }

    // ── 말풍선 ──────────────────────────────────────────

    private fun showBubble(slot: Slot, size: Pair<Int, Int>) {
        slot.bubbleParams.width = size.first
        slot.bubbleParams.height = size.second
        positionBubble(slot, force = true)
        if (!slot.bubbleAdded) {
            if (passThrough) {
                slot.bubbleParams.flags = slot.bubbleParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                slot.bubbleParams.alpha = PASS_ALPHA
            } else {
                slot.bubbleParams.flags = slot.bubbleParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                slot.bubbleParams.alpha = 1f
            }
            wm.addView(slot.bubble, slot.bubbleParams)
            slot.bubbleAdded = true
        } else {
            wm.updateViewLayout(slot.bubble, slot.bubbleParams)
        }
    }

    private fun hideBubble(slot: Slot) {
        if (!slot.bubbleAdded) return
        try { wm.removeView(slot.bubble) } catch (_: Exception) {}
        slot.bubbleAdded = false
    }

    private fun positionBubble(slot: Slot, force: Boolean = false) {
        val e = slot.engine
        val bp = slot.bubbleParams
        val bw = bp.width
        val bh = bp.height
        val clear = 7.5f * u
        val margin = (6 * dp).roundToInt()
        val left = (e.centerX - bw / 2f).roundToInt().coerceIn(margin, (screenW - bw - margin).coerceAtLeast(margin))
        // 보통은 머리 위에, 천장에 매달려 있어서 위에 자리가 없으면 아래에 띄워요
        var top = (e.centerY - clear - bh).roundToInt()
        val below = top < statusTop + margin
        if (below) top = (e.centerY + clear).roundToInt()
        slot.bubble.tailOnTop = below
        slot.bubble.tailX = e.centerX - left
        if (force || left != bp.x || top != bp.y) {
            bp.x = left
            bp.y = top
            if (slot.bubbleAdded && !force) wm.updateViewLayout(slot.bubble, bp)
        }
    }

    // ── 대화 ────────────────────────────────────────────

    private fun handleSay(petId: String?, text: String) {
        val slot = petId?.let { slots[it] } ?: slots.values.firstOrNull() ?: return
        val seq = ++slot.seq
        showBubble(slot, slot.bubble.showThinking())
        slot.engine.thinking = true
        slot.chat.send(text, slot.engine.describe(), slot.spec.name, PetPalette.nameOf(slot.spec.color)) { reply ->
            if (seq != slot.seq || !isRunning || slots[slot.spec.id] !== slot) return@send
            slot.engine.thinking = false
            showBubble(slot, slot.bubble.showText(reply.text))
            slot.bubbleHideAt = world.time + (2.5f + reply.text.length * 0.09f).coerceIn(3.5f, 12f)
            slot.engine.command(reply.commands)
        }
    }

    private fun openChat(petId: String) {
        val i = Intent(this, ChatActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_PET, petId)
        try { startActivity(i) } catch (_: Exception) {}
    }
}
