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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import com.loosehands.pet.engine.PetEngine
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 앱을 나가도 펫이 화면에 남아 있게 해주는 포그라운드 서비스.
 * "다른 앱 위에 표시" 창 두 개(펫, 말풍선)를 띄우고 매 프레임 엔진을 돌려요.
 */
class PetService : Service() {

    companion object {
        const val ACTION_START = "com.loosehands.pet.START"
        const val ACTION_STOP = "com.loosehands.pet.STOP"
        const val ACTION_SAY = "com.loosehands.pet.SAY"
        const val EXTRA_TEXT = "text"
        private const val CHANNEL = "pet"
        private const val NOTI_ID = 1

        @Volatile
        var isRunning = false
            private set

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, PetService::class.java).setAction(ACTION_START))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, PetService::class.java).setAction(ACTION_STOP))
        }

        fun say(ctx: Context, text: String) {
            val i = Intent(ctx, PetService::class.java).setAction(ACTION_SAY).putExtra(EXTRA_TEXT, text)
            if (isRunning) ctx.startService(i) else ctx.startForegroundService(i)
        }
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private lateinit var chat: ClaudeChat
    private val engine = PetEngine()
    private val handler = Handler(Looper.getMainLooper())

    private var petView: PetView? = null
    private lateinit var petParams: WindowManager.LayoutParams
    private lateinit var bubble: BubbleView
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private var bubbleAdded = false
    private var bubbleHideAt = Float.MAX_VALUE

    private var dp = 1f
    private var u = 12f
    private var screenW = 1080
    private var statusTop = 0
    private var lastFrame = 0L
    private var screenOn = true
    private var frameScheduled = false
    private var requestSeq = 0

    private val frameCallback = Choreographer.FrameCallback { t -> onFrame(t) }

    // ── 수명주기 ────────────────────────────────────────

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        prefs = Prefs(this)
        chat = ClaudeChat(prefs)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        dp = resources.displayMetrics.density
        startInForeground()

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        setupWindows()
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
            ACTION_SAY -> intent.getStringExtra(EXTRA_TEXT)?.let { if (it.isNotBlank()) handleSay(it.trim()) }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        frameScheduled = false
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        petView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        if (bubbleAdded) try { wm.removeView(bubble) } catch (_: Exception) {}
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

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "펫이 화면에 있을 때", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
        val chatIntent = PendingIntent.getActivity(
            this, 0, Intent(this, ChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, PetService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val name = Prefs(this).petName
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pet)
            .setContentTitle("${name.josa("이", "가")} 화면에서 놀고 있어요")
            .setContentText("눌러서 말 걸기")
            .setContentIntent(chatIntent)
            .addAction(Notification.Action.Builder(null, "집어넣기", stopIntent).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTI_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTI_ID, n)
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
    private fun setupWindows() {
        u = prefs.sizeDp * dp
        engine.unit = u
        updateScreen()

        val view = PetView(this, engine)
        petParams = overlayParams((20 * u).roundToInt(), (18 * u).roundToInt())
        placePetWindow(force = true)
        view.setOnTouchListener(PetTouch())
        wm.addView(view, petParams)
        petView = view

        bubble = BubbleView(this)
        bubbleParams = overlayParams(1, 1)
        bubble.setOnClickListener { hideBubble() }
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
            engine.setScreen(screenW.toFloat(), top + 8 * dp, (h - bottomInset).toFloat() - 6 * dp)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            screenW = dm.widthPixels
            top = dimen("status_bar_height")
            bottomInset = dimen("navigation_bar_height")
            engine.setScreen(screenW.toFloat(), top + 8 * dp, (dm.heightPixels - bottomInset).toFloat() - 6 * dp)
        }
        statusTop = top
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun dimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun placePetWindow(force: Boolean = false) {
        val wx = (engine.x - 10 * u).roundToInt()
        val wy = (engine.y - 16.5f * u).roundToInt()
        if (force || wx != petParams.x || wy != petParams.y) {
            petParams.x = wx
            petParams.y = wy
            petView?.let { wm.updateViewLayout(it, petParams) }
        }
        petView?.originX = wx.toFloat()
        petView?.originY = wy.toFloat()
    }

    // ── 프레임 ──────────────────────────────────────────

    private fun scheduleFrame() {
        if (frameScheduled || !isRunning) return
        frameScheduled = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun onFrame(t: Long) {
        frameScheduled = false
        if (!isRunning || petView == null) return
        val dt = if (lastFrame == 0L) 1f / 60f else (t - lastFrame) / 1e9f
        lastFrame = t
        engine.update(dt)
        placePetWindow()
        petView?.invalidate()

        if (bubbleAdded) {
            bubble.tick(dt)
            positionBubble()
            if (!bubble.thinking && !bubble.isTyping && engine.time > bubbleHideAt) hideBubble()
        }
        if (screenOn) scheduleFrame()
    }

    // ── 말풍선 ──────────────────────────────────────────

    private fun showBubble(size: Pair<Int, Int>) {
        bubbleParams.width = size.first
        bubbleParams.height = size.second
        positionBubble(force = true)
        if (!bubbleAdded) {
            wm.addView(bubble, bubbleParams)
            bubbleAdded = true
        } else {
            wm.updateViewLayout(bubble, bubbleParams)
        }
    }

    private fun hideBubble() {
        if (!bubbleAdded) return
        try { wm.removeView(bubble) } catch (_: Exception) {}
        bubbleAdded = false
    }

    private fun positionBubble(force: Boolean = false) {
        val bw = bubbleParams.width
        val bh = bubbleParams.height
        val headTop = engine.y + engine.bob * u - (engine.pose.height + 0.8f) * u * engine.sy.value
        val margin = (6 * dp).roundToInt()
        val left = (engine.x - bw / 2f).roundToInt().coerceIn(margin, (screenW - bw - margin).coerceAtLeast(margin))
        val top = (headTop - bh).roundToInt().coerceAtLeast(statusTop)
        bubble.tailX = engine.x - left
        if (force || left != bubbleParams.x || top != bubbleParams.y) {
            bubbleParams.x = left
            bubbleParams.y = top
            if (bubbleAdded && !force) wm.updateViewLayout(bubble, bubbleParams)
        }
    }

    // ── 대화 ────────────────────────────────────────────

    private fun handleSay(text: String) {
        val seq = ++requestSeq
        showBubble(bubble.showThinking())
        engine.thinking = true
        chat.send(text, engine.describe()) { reply ->
            if (seq != requestSeq || !isRunning) return@send
            engine.thinking = false
            showBubble(bubble.showText(reply.text))
            bubbleHideAt = engine.time + (2.5f + reply.text.length * 0.09f).coerceIn(3.5f, 12f)
            engine.command(reply.commands)
        }
    }

    private fun openChat() {
        val i = Intent(this, ChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(i) } catch (_: Exception) {}
    }

    // ── 터치 ────────────────────────────────────────────

    private inner class PetTouch : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@PetService).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var downTime = 0L
        private var lastX = 0f
        private var lastY = 0f
        private var lastT = 0L
        private var vx = 0f
        private var vy = 0f
        private var dragging = false
        private val longPress = Runnable { startDrag() }

        private fun startDrag() {
            if (dragging) return
            dragging = true
            engine.beginDrag(downX, downY)
            engine.dragTo(lastX, lastY)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    lastX = downX; lastY = downY
                    downTime = e.eventTime; lastT = downTime
                    vx = 0f; vy = 0f
                    dragging = false
                    handler.postDelayed(longPress, 280)
                }
                MotionEvent.ACTION_MOVE -> {
                    val x = e.rawX
                    val y = e.rawY
                    val dt = (e.eventTime - lastT).coerceAtLeast(1) / 1000f
                    vx = vx * 0.5f + 0.5f * (x - lastX) / dt
                    vy = vy * 0.5f + 0.5f * (y - lastY) / dt
                    lastX = x; lastY = y; lastT = e.eventTime
                    if (!dragging && hypot(x - downX, y - downY) > slop) {
                        handler.removeCallbacks(longPress)
                        startDrag()
                    }
                    if (dragging) engine.dragTo(x, y)
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    if (dragging) {
                        // 손을 뗀 지 오래됐으면 던지지 않고 그냥 내려놔요
                        val stale = e.eventTime - lastT > 80
                        engine.endDrag(if (stale) 0f else vx, if (stale) 0f else vy)
                    } else {
                        engine.poke()
                        openChat()
                    }
                    dragging = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    if (dragging) engine.endDrag(0f, 0f)
                    dragging = false
                }
            }
            return true
        }
    }
}
