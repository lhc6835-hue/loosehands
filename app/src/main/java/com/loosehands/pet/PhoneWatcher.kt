package com.loosehands.pet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.loosehands.pet.engine.PetWorld
import java.util.Calendar

/**
 * 배터리와 시계를 보고 펫 세상에 알려줘요. 권한은 필요 없어요.
 * canReact가 false일 때(화면이 꺼졌거나 잠겨 있을 때)는 상태만 바꾸고 반응(번쩍, 한숨)은 안 해요. 아무도 못 보니까요.
 */
class PhoneWatcher(
    private val ctx: Context,
    private val world: PetWorld,
    private val canReact: () -> Boolean = { true },
) {
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED) onBattery(intent) else updateClock()
        }
    }

    fun start() {
        if (registered) return
        registered = true
        updateClock()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        // 배터리 상태는 등록하자마자 지금 값이 돌아와요(처음 한 번은 기준만 잡아요)
        try {
            ctx.registerReceiver(receiver, filter)?.let { onBattery(it) }
        } catch (_: Exception) {
            registered = false
        }
    }

    fun stop() {
        if (!registered) return
        registered = false
        try { ctx.unregisterReceiver(receiver) } catch (_: Exception) {}
    }

    fun updateClock() {
        val c = Calendar.getInstance()
        world.setClock(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }

    private fun onBattery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        // 꽂혀 있으면 충전 중으로 봐요(배터리 보호 모드라 85%에서 멈춰 있어도요)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val full = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_FULL
        world.setBattery(level * 100 / scale, plugged, full, react = canReact())
    }
}
