package com.loosehands.pet.engine

/**
 * 장난감 공. 위치는 화면 픽셀(공 가운데)이에요.
 * 움직임(중력, 튕기기, 구르기)은 PetWorld가 계산하고, 펫들은 PlayBall 행동으로 쫓아가서 차거나 가져와요.
 */
class Ball(var x: Float, var y: Float) {
    var vx = 0f
    var vy = 0f
    /** 굴러가며 도는 각도(도) */
    var spin = 0f
    /** 튕길 때 납작해지는 정도(1이 원래 모양) */
    var squash = 1f
    /** 공을 머리에 이고 있는 펫 */
    var held: PetEngine? = null
    /** 머리에 올려지는 순간의 어긋남. 확 붙지 않고 금방 스르륵 올라가게 줄여나가요 */
    var holdOf: PetEngine? = null
    var holdOx = 0f
    var holdOy = 0f
    /** 사용자가 손가락으로 잡고 있음 */
    var grabbed = false
    /** 바닥에 가만히 있은 시간(초) */
    var restTime = 0f
    /** 치워졌음 */
    var gone = false
    /** 누가 차거나 던질 때마다 늘어나요(다른 펫들이 알아채고 끼어들게) */
    var kicks = 0
    var lastKicker: PetEngine? = null
    var lastKickAt = -999f

    /** 공 반지름(칸) */
    companion object {
        const val RADIUS = 2.4f
    }
}
