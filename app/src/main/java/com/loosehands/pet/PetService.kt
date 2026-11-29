package com.loosehands.pet

import android.annotation.SuppressLint
import android.app.KeyguardManager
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
import android.os.SystemClock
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
        const val ACTION_BALL = "com.loosehands.pet.BALL"
        const val ACTION_CINEMA = "com.loosehands.pet.CINEMA"
        const val EXTRA_ON = "on"
        const val EXTRA_TEXT = "text"
        const val EXTRA_PET = "pet"
        private const val CHANNEL = "pet"
        private const val NOTI_ID = 1
        /** 평소에 쓰는 작은 창 한 변(칸). 걷기/서 있기/벽에 붙기 등 대부분(95%)이 들어가요 */
        private const val SMALL = 15f
        /** 점프로 쭉 늘어나거나 망치를 들거나, 들려서 대롱대롱할 때 쓰는 큰 창 한 변(칸) */
        private const val BIG = 21f
        /** 안 쓰는 창을 치워두는 화면 밖 위치 */
        private const val OFF = -30000
        /** 창을 바꿔 쓸 때 전에 쓰던 창을 몇 프레임 더 남겨둘지(깜빡임 방지) */
        private const val OVERLAP_FRAMES = 3
        /** 공 창 한 변(칸). 공(지름 약 5칸)이 납작해져도 들어가고, 아래로 그림자 자리가 조금 남아요. 이게 곧 공을 잡을 수 있는 범위라 너무 크지 않게 */
        private const val BALL_WIN = 8f
        /** 창 위쪽에서 공 가운데까지(칸). 그림자가 공 밑에 생겨서 공을 창의 위쪽에 둬요 */
        private const val BALL_TOP = 3f
        /** 프레임 간격 하한. 120Hz는 60fps로, 90Hz·60Hz는 그대로 돌아요 */
        private const val MIN_FRAME_NS = 10_000_000L
        /** 효과(하트, Z…) 창 투명도. 0.8 이하여야 아래 앱으로 터치가 통과돼요(안드로이드 12+) */
        private const val FX_ALPHA = 0.75f
        /** 다른 앱에서 타이핑 중일 때 펫 투명도. 두 마리가 겹쳐도 터치가 통과되게 낮게 */
        private const val PASS_ALPHA = 0.5f
        /** 영화관 모드 펫 투명도. 터치가 아래 영상 앱으로 통과하려면 0.8 이하여야 해요 */
        private const val CINEMA_ALPHA = 0.8f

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

        /** 영화관 모드 켜기/끄기. 펫이 안 나와 있으면 설정만 저장해 뒀다가 나올 때 적용해요 */
        fun setCinema(ctx: Context, on: Boolean) {
            if (isRunning) ctx.startService(Intent(ctx, PetService::class.java).setAction(ACTION_CINEMA).putExtra(EXTRA_ON, on))
            else Prefs(ctx).cinema = on
        }

        /** 공 던지기(설정 화면/알림에서) */
        fun throwBall(ctx: Context) {
            if (isRunning) ctx.startService(Intent(ctx, PetService::class.java).setAction(ACTION_BALL))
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
        /** 크기가 고정된 창 두 개(작은/큰)를 바꿔 써요. 실행 중엔 창 크기를 절대 안 바꿔요. */
        val small = PetView(this@PetService, engine, palette)
        val smallParams = overlayParams((SMALL * u).roundToInt(), (SMALL * u).roundToInt())
        val big = PetView(this@PetService, engine, palette).apply { showing = false }
        val bigParams = overlayParams((BIG * u).roundToInt(), (BIG * u).roundToInt()).apply {
            x = OFF
            y = OFF
        }
        var useBig = false
        /** 작은 창에 다시 들어가기 시작한 시각(초). 아니면 -1 */
        var fitSince = -1f
        /** 바꾸기 전에 쓰던 창과 남은 프레임 수 */
        var retiring: PetView? = null
        var retireFrames = 0
        /** 손가락이 닿아 있음. 이땐 손가락이 닿은 창을 화면 밖으로 치우지 않아요(손동작이 끊길 수 있어서) */
        var touching = false
        /** 손가락을 뗀 뒤 치울 창 */
        var parkLater: PetView? = null
        /** 마지막으로 그린 그림의 요약(같으면 다시 안 그려요) */
        var lastKey = 0L
        /** 창이 움직인 뒤 몇 프레임은 무조건 다시 그려요(창 위치가 늦게 반영되는 걸 바로잡으려고) */
        var settleFrames = 0
        /** 지난 프레임에 자기 창에 효과를 그렸는지(효과가 끝나면 한 번 더 그려서 지워요) */
        var hadFx = false

        val activeView get() = if (useBig) big else small
        val activeParams get() = if (useBig) bigParams else smallParams
        fun paramsOf(v: PetView) = if (v === big) bigParams else smallParams
        val bubble = BubbleView(this@PetService).apply { setPalette(palette) }
        val bubbleParams = overlayParams(1, 1)
        var bubbleAdded = false
        var bubbleHideAt = Float.MAX_VALUE
        /** 말풍선 크기를 바꾼 직후 몇 프레임은 위치를 안 옮겨요(크기 확정 전에 옮기면 창이 얼어요) */
        var bubbleHold = 0
        val chat = ClaudeChat(prefs)
        var seq = 0

        fun update(sp: PetSpec) {
            spec = sp
            engine.name = sp.name
            if (palette.body != sp.color) {
                palette = PetPalette(sp.color)
                small.palette = palette
                big.palette = palette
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
    private var frameCount = 0L
    private var screenOn = true
    /** 화면이 꺼진 시각(elapsedRealtime, ms). 다시 켜졌을 때 얼마나 꺼져 있었는지 재요 */
    private var screenOffAt = 0L
    /** 화면은 켜졌는데 잠금 화면이라 펫이 안 보여요. 잠금을 풀면 기지개 켜요 */
    private var wakePending = false
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    /** 펫이 보일 때만 배터리/화면 반응을 해요(잠금 화면엔 펫이 안 떠요) */
    private fun petsVisible() = screenOn && keyguard?.isKeyguardLocked != true
    private val phone by lazy { PhoneWatcher(this, world) { petsVisible() } }
    private var frameScheduled = false
    /** 창들에 마지막으로 적용한 영화관 모드 상태 */
    private var appliedCinema = false
    private var menu: MenuOverlay? = null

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
        world.unit = u
        updateScreen()
        syncPets()
        addEffects()
        addBallWindow()
        world.setCinema(prefs.cinema)
        applyCinema()
        syncMenu()
        addImeProbe()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        phone.start()
        scheduleFrame()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> reload()
            ACTION_BALL -> {
                prefs.ballOut = true
                if (!world.cinema) world.throwBallIn()
            }
            ACTION_CINEMA -> world.setCinema(intent.getBooleanExtra(EXTRA_ON, !world.cinema))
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
        phone.stop()
        for (slot in slots.values) removeSlotWindows(slot)
        slots.clear()
        probe?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        probe = null
        effects?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        effects = null
        ballView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        ballView = null
        menu?.remove()
        menu = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateScreen()
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    if (screenOffAt == 0L) screenOffAt = SystemClock.elapsedRealtime()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    lastFrame = 0L
                    scheduleFrame()
                    phone.updateClock()
                    // 잠금 화면이면 펫이 안 보이니까 잠금을 풀 때까지 기다려요
                    if (keyguard?.isKeyguardLocked == true) wakePending = true else wokeUp()
                }
                Intent.ACTION_USER_PRESENT -> if (wakePending) wokeUp()
            }
        }
    }

    /** 화면이 다시 보이게 됐어요. 한참 꺼져 있었으면 펫들이 기지개를 켜요 */
    private fun wokeUp() {
        wakePending = false
        val off = screenOffAt
        screenOffAt = 0L
        if (off == 0L) return
        world.screenOn((SystemClock.elapsedRealtime() - off) / 1000f)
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
        val ballIntent = PendingIntent.getService(
            this, 2, Intent(this, PetService::class.java).setAction(ACTION_BALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cinemaOn = appliedCinema
        val cinemaIntent = PendingIntent.getService(
            this, 3, Intent(this, PetService::class.java).setAction(ACTION_CINEMA).putExtra(EXTRA_ON, !cinemaOn),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = when {
            cinemaOn -> "영화관 모드: 다 같이 화면 보는 중"
            specs.size == 1 -> "${specs[0].name.josa("이", "가")} 화면에서 놀고 있어요"
            else -> "펫 ${specs.size}마리가 화면에서 놀고 있어요"
        }
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pet)
            .setContentTitle(title)
            .setContentText("눌러서 말 걸기")
            .setContentIntent(chatIntent)
        if (!cinemaOn) b.addAction(Notification.Action.Builder(null, "공 던지기", ballIntent).build())
        b.addAction(Notification.Action.Builder(null, if (cinemaOn) "영화관 끄기" else "영화관 모드", cinemaIntent).build())
        b.addAction(Notification.Action.Builder(null, "집어넣기", stopIntent).build())
        return b.setOngoing(true).build()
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
            world.unit = u
            updateScreen()
            ballView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            ballView = null
            addBallWindow()
        }
        syncPets()
        syncBall()
        syncMenu()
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
        for (p in listOf(slot.smallParams, slot.bigParams)) setTouchMode(p, pet = true)
        slot.small.withFx = appliedCinema
        slot.big.withFx = appliedCinema
        // 두 창이 같은 손동작 처리기를 같이 써요(누른 창이 바뀌어도 하나의 손동작으로 이어져요)
        val gesture = PetGesture(slot.engine, onPress = { slot.touching = it }) { openChat(slot.spec.id) }
        for (v in listOf(slot.small, slot.big)) {
            v.setOnTouchListener { _, e -> gesture.onTouch(e.actionMasked, e.rawX, e.rawY, e.eventTime) }
        }
        wm.addView(slot.small, slot.smallParams)
        wm.addView(slot.big, slot.bigParams)
        slot.bubble.setOnClickListener { hideBubble(slot) }
    }

    private fun removeSlotWindows(slot: Slot) {
        slot.chat.close()
        try { wm.removeView(slot.small) } catch (_: Exception) {}
        try { wm.removeView(slot.big) } catch (_: Exception) {}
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
        updateMenuBounds()
    }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun dimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private val bb = FloatArray(4)

    /**
     * 펫 창 놓기.
     *
     * 안드로이드는 창 크기를 바꾸면 새 크기로 다시 그려질 때까지 창을 붙잡아두는데, 그 사이에
     * 창을 또 옮기면(펫이 움직이면 매 프레임 옮겨요) 확정이 계속 미뤄져서 창이 통째로 얼어요.
     * 그래서 실행 중엔 창 크기를 절대 바꾸지 않아요. 대신 크기가 고정된 창 두 개를 바꿔 써요.
     *  - 작은 창(15칸): 평소. 창이 작을수록 펫 주변을 눌러도 아래 앱이 받아요
     *  - 큰 창(21칸): 들려 있거나 떨어질 때, 점프로 쭉 늘어나거나 망치를 들어 작은 창을 넘칠 때
     * 위치 옮기기는 얼지 않아요. 안 쓰는 창은 화면 밖에 치워두고 그리지 않아요.
     */
    /** 펫 창 자리를 맞춰요. 창이 움직였거나 바뀌었으면 true */
    private fun placePetWindow(slot: Slot, force: Boolean = false): Boolean {
        var moved = false
        val e = slot.engine
        e.bounds(bb)
        val pad = 0.6f * u
        val bw = bb[2] - bb[0] + 2 * pad
        val bh = bb[3] - bb[1] + 2 * pad
        val cx = (bb[0] + bb[2]) / 2f
        val cy = (bb[1] + bb[3]) / 2f
        val smallPx = SMALL * u

        // 작은 창 / 큰 창 고르기
        // 영화관에선 효과를 펫 창 안에 그려서, 효과가 있는 동안엔 큰 창을 써요(잘리지 않게)
        val needBig = e.isAirborne || bw > smallPx || bh > smallPx || (appliedCinema && e.particles.isNotEmpty())
        if (needBig) {
            slot.fitSince = -1f
            if (!slot.useBig) {
                switchWindow(slot, toBig = true, force = force)
                moved = true
            }
        } else if (slot.useBig) {
            // 다시 작아져도 바로 안 바꾸고, 조금 지켜본 다음에 바꿔요(왔다 갔다 방지)
            if (slot.fitSince < 0f) slot.fitSince = world.time
            if (world.time - slot.fitSince > 0.4f) {
                slot.fitSince = -1f
                switchWindow(slot, toBig = false, force = force)
                moved = true
            }
        }

        // 쓰는 창을 펫 가운데에 놓아요(바닥선 아래로는 안 내려가게)
        val p = slot.activeParams
        val size = p.width
        // 바닥 모서리에서 몸을 돌릴 땐 몸 뒤쪽이 바닥선 아래로 살짝 내려가요. 그땐 잘리지 않게 그만큼만 허용해요
        val maxBottom = maxOf(floorNow + 1.2f * u, bb[3] + pad)
        val wx = (cx - size / 2f).roundToInt()
        val wy = if (appliedCinema && e.surface == PetEngine.FLOOR && !e.isFree) {
            // 영화관: 효과(하트, Z)를 펫 창 안에 그려서 머리 위 자리가 필요해요.
            // 발밑이 잘리지 않는 한에서, 몸과 효과가 다 들어가게 창을 놓아요
            var fxTop = Float.MAX_VALUE
            val ps = e.particles
            for (i in ps.indices) fxTop = minOf(fxTop, ps[i].y - 1.5f * u)
            maxOf(bb[3] + pad - size, minOf(maxBottom - size, bb[1] - pad, fxTop)).roundToInt()
        } else {
            minOf(cy - size / 2f, maxBottom - size).roundToInt()
        }
        if (moveWindow(slot.activeView, p, wx, wy, force)) moved = true

        // 바꾸기 전 창은 몇 프레임 더 그 자리에서 보여준 다음 치워요(깜빡임 방지)
        val old = slot.retiring
        if (old != null && --slot.retireFrames <= 0) {
            old.showing = false
            old.invalidate()
            if (slot.touching) slot.parkLater = old else moveWindow(old, slot.paramsOf(old), OFF, OFF, force)
            slot.retiring = null
        }
        val park = slot.parkLater
        if (park != null && (!slot.touching || park === slot.activeView)) {
            if (park !== slot.activeView) moveWindow(park, slot.paramsOf(park), OFF, OFF, force)
            slot.parkLater = null
        }
        return moved
    }

    private fun switchWindow(slot: Slot, toBig: Boolean, force: Boolean) {
        val from = slot.activeView
        slot.useBig = toBig
        slot.activeView.showing = true
        // 앞서 치우던(치울) 창이 지금 쓸 창이면 그냥 이어서 써요
        if (slot.retiring === slot.activeView) slot.retiring = null
        if (slot.parkLater === slot.activeView) slot.parkLater = null
        if (force) {
            from.showing = false
            moveWindow(from, slot.paramsOf(from), OFF, OFF, force = true)
        } else {
            slot.retiring = from
            slot.retireFrames = OVERLAP_FRAMES
        }
    }

    /** 창을 옮겨요. 실제로 움직였으면 true */
    private fun moveWindow(v: View, p: WindowManager.LayoutParams, x: Int, y: Int, force: Boolean): Boolean {
        if (!force && p.x == x && p.y == y) return false
        p.x = x
        p.y = y
        if (!force) try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
        return true
    }

    // ── 공 창 ───────────────────────────────────────────

    /** 공 한 개를 그리는 창. 크기는 고정이고 공을 따라 위치만 옮겨요. 잡아서 던질 수 있어요 */
    private inner class BallView : View(this@PetService) {
        private val loc = IntArray(2)
        var showing = false

        override fun onDraw(canvas: android.graphics.Canvas) {
            if (!showing) return
            val b = world.ball ?: return
            getLocationOnScreen(loc)
            PetPainter.drawBall(canvas, b, u, loc[0].toFloat(), loc[1].toFloat(), floorNow)
        }
    }

    private var ballView: BallView? = null
    private lateinit var ballParams: WindowManager.LayoutParams

    @SuppressLint("ClickableViewAccessibility")
    private fun addBallWindow() {
        val size = (BALL_WIN * u).roundToInt()
        ballParams = overlayParams(size, size).apply {
            x = OFF
            y = OFF
            if (passThrough) {
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                alpha = PASS_ALPHA
            }
        }
        val v = BallView()
        val gesture = BallGesture(world)
        v.setOnTouchListener { _, e -> gesture.onTouch(e.actionMasked, e.rawX, e.rawY, e.eventTime) }
        try {
            wm.addView(v, ballParams)
            ballView = v
        } catch (_: Exception) {
        }
    }

    /** 설정에 맞춰 공을 꺼내거나 치워요 */
    private fun syncBall() {
        // 영화관에선 공을 잠깐 치워둬요(끝나면 다시 꺼내요)
        if (prefs.ballOut && !world.cinema) {
            if (world.ball == null) {
                world.spawnBall(screenW * (0.3f + 0.4f * Math.random().toFloat()), floorNow - 3f * u)
            }
        } else {
            world.removeBall()
        }
    }

    private fun placeBallWindow() {
        val v = ballView ?: return
        val b = world.ball
        if (b == null) {
            if (v.showing) {
                v.showing = false
                v.invalidate()
                moveWindow(v, ballParams, OFF, OFF, force = false)
            }
            return
        }
        val wasShowing = v.showing
        v.showing = true
        val size = ballParams.width
        if (moveWindow(v, ballParams, (b.x - size / 2f).roundToInt(), (b.y - BALL_TOP * u).roundToInt(), force = false)) ballSettle = 6
        // 공이 가만히 있으면 다시 안 그려요
        var key = ((b.x - ballParams.x) * 2f).roundToInt().toLong()
        key = key * 1000003L + ((b.y - ballParams.y) * 2f).roundToInt()
        key = key * 1000003L + (b.spin * 2f).roundToInt()
        key = key * 1000003L + (b.squash * 256f).roundToInt()
        key = key * 1000003L + (floorNow * 2f).roundToInt()
        if (!wasShowing || key != ballKey || ballSettle > 0) {
            v.invalidate()
            ballKey = key
        }
        if (ballSettle > 0) ballSettle--
    }

    private var ballKey = 0L
    private var ballSettle = 0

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
        if (!isRunning) return
        // 120Hz 화면에서도 초당 60번만 움직여요. 창 옮기기 요청이 반으로 줄어서 덜 끊겨요
        if (lastFrame != 0L && t - lastFrame < MIN_FRAME_NS) {
            if (screenOn) scheduleFrame()
            return
        }
        val dt = if (lastFrame == 0L) 1f / 60f else (t - lastFrame) / 1e9f
        lastFrame = t
        frameCount++
        if (slots.isEmpty()) {
            if (screenOn) scheduleFrame()
            return
        }
        followKeyboard(dt)
        world.update(dt)
        if (world.cinema != appliedCinema) applyCinema()
        // 효과(Z, 하트…)는 화면 전체 창이라 있을 때만, 초당 30번만 다시 그려요(마지막 한 번은 지우려고 더 그려요)
        // 영화관 모드에선 화면 전체 효과 창을 꺼두고 효과를 펫 창 안에 그려요(영상 위에 큰 투명 창이 있으면 폰 전체가 버벅여요)
        var anyFx = false
        for (slot in slots.values) if (slot.engine.particles.isNotEmpty()) anyFx = true
        if (!appliedCinema && ((anyFx && frameCount % 2 == 0L) || (!anyFx && effectsDirty))) {
            effects?.invalidate()
            effectsDirty = anyFx
        }
        placeBallWindow()
        for (slot in slots.values) {
            if (placePetWindow(slot)) slot.settleFrames = 6
            // 그림이 그대로면 다시 그리지 않아요. 가만히 있을 땐 화면 합성할 게 없어져서 폰이 덜 바빠요
            val p = slot.activeParams
            val key = slot.engine.drawKey(p.x.toFloat(), p.y.toFloat())
            val ownFx = appliedCinema && slot.engine.particles.isNotEmpty()
            if (key != slot.lastKey || slot.settleFrames > 0 || ownFx || slot.hadFx) {
                slot.activeView.invalidate()
                slot.lastKey = key
            }
            slot.hadFx = ownFx
            if (slot.settleFrames > 0) slot.settleFrames--
            slot.retiring?.invalidate()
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
        // 키보드가 아무리 커도 펫이 지낼 공간은 남겨둬요(단, 원래 바닥보다 아래로는 안 가요)
        return f.coerceAtLeast(minOf(normalFloor, topF + 30 * u))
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
                applyPassThrough(slot.smallParams, slot.small, pet = true)
                applyPassThrough(slot.bigParams, slot.big, pet = true)
                if (slot.bubbleAdded) applyPassThrough(slot.bubbleParams, slot.bubble)
            }
            ballView?.let { applyPassThrough(ballParams, it) }
            // 타이핑 중엔 메뉴 버튼도 숨겨요(입력창을 가릴 수 있어서)
            menu?.setHidden(passThrough)
            // 타이핑 중엔 효과 창을 숨겨요(투명한 창이 겹치면 터치가 막힐 수 있어서)
            updateEffectsWindow()
        }
    }

    private fun applyPassThrough(p: WindowManager.LayoutParams, v: View, pet: Boolean = false) {
        setTouchMode(p, pet)
        try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
    }

    /**
     * 터치를 아래 앱으로 통과시킬지. 다른 앱에서 타이핑 중이거나, (펫 창은) 영화관 모드일 때 통과시켜요.
     * 안드로이드 12부터는 0.8보다 진한 창은 터치를 통과시켜주지 않아서 살짝 투명하게 해요
     */
    private fun setTouchMode(p: WindowManager.LayoutParams, pet: Boolean) {
        val cinema = pet && appliedCinema
        p.flags = if (passThrough || cinema) p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        p.alpha = when {
            passThrough -> PASS_ALPHA
            cinema -> CINEMA_ALPHA
            else -> 1f
        }
    }

    /**
     * 화면 전체 효과 창: 타이핑 중이거나 영화관 모드면 꺼둬요.
     * 투명한 창끼리 겹치면 불투명도가 더해져서(0.8 + 0.75) 아래 앱으로 터치가 안 가고,
     * 영상 위에 화면 전체 창이 있으면 폰이 영상을 매번 다시 합성하느라 버벅여요.
     */
    private fun updateEffectsWindow() {
        val v = effects ?: return
        val a = if (passThrough || appliedCinema) 0f else FX_ALPHA
        if (effectsParams.alpha == a) return
        effectsParams.alpha = a
        try { wm.updateViewLayout(v, effectsParams) } catch (_: Exception) {}
        // 다시 보일 땐 예전 그림이 남아 있지 않게 새로 그려요
        if (a > 0f) v.invalidate()
    }

    // ── 영화관 모드 ─────────────────────────────────────

    /** 영화관 모드가 켜지거나 꺼졌을 때(메뉴, 알림, 설정, 말로 부탁 어디서든) 창들을 맞춰요 */
    private fun applyCinema() {
        appliedCinema = world.cinema
        prefs.cinema = appliedCinema
        syncBall()
        for (slot in slots.values) {
            slot.small.withFx = appliedCinema
            slot.big.withFx = appliedCinema
            applyPassThrough(slot.smallParams, slot.small, pet = true)
            applyPassThrough(slot.bigParams, slot.big, pet = true)
            slot.settleFrames = 6
        }
        updateEffectsWindow()
        menu?.setDim(appliedCinema)
        getSystemService(NotificationManager::class.java).notify(NOTI_ID, buildNotification())
    }

    // ── 화면 메뉴 ───────────────────────────────────────

    private fun syncMenu() {
        if (!prefs.menuButton) {
            menu?.remove()
            return
        }
        val m = menu ?: MenuOverlay(this, wm, prefs) { menuItems() }.also { menu = it }
        updateMenuBounds()
        m.setDim(appliedCinema)
        m.setHidden(passThrough)
        m.show()
    }

    private fun updateMenuBounds() {
        menu?.setBounds(screenW, statusTop + (8 * dp).toInt(), normalFloor.toInt())
    }

    private fun menuItems(): List<MenuOverlay.Item> {
        val list = ArrayList<MenuOverlay.Item>()
        if (world.cinema) {
            list.add(MenuOverlay.Item("영화관 모드 끄기") { world.setCinema(false) })
        } else {
            list.add(MenuOverlay.Item("영화관 모드 켜기") { world.setCinema(true) })
            if (world.ball == null) {
                list.add(MenuOverlay.Item("공 꺼내기") {
                    prefs.ballOut = true
                    world.throwBallIn()
                })
            } else {
                list.add(MenuOverlay.Item("공 던지기") { world.throwBallIn() })
                list.add(MenuOverlay.Item("공 치우기") {
                    prefs.ballOut = false
                    syncBall()
                })
            }
        }
        slots.keys.firstOrNull()?.let { id -> list.add(MenuOverlay.Item("말 걸기") { openChat(id) }) }
        list.add(MenuOverlay.Item("설정 열기") {
            try {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
            }
        })
        list.add(MenuOverlay.Item("메뉴 버튼 숨기기") {
            prefs.menuButton = false
            menu?.remove()
        })
        list.add(MenuOverlay.Item("펫 집어넣기", danger = true) { stopSelf() })
        return list
    }

    // ── 말풍선 ──────────────────────────────────────────

    private fun showBubble(slot: Slot, size: Pair<Int, Int>) {
        if (!slot.bubbleAdded || slot.bubbleParams.width != size.first || slot.bubbleParams.height != size.second) {
            slot.bubbleHold = 8
        }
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
        if (!force && slot.bubbleHold > 0) {
            // 크기를 막 바꿨으면 잠깐 제자리에서 꼬리만 펫 쪽으로 돌려요
            slot.bubbleHold--
            slot.bubble.tailX = e.centerX - bp.x
            return
        }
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
