package com.loosehands.pet

import android.content.Context
import com.loosehands.pet.engine.PetPalette
import org.json.JSONArray
import org.json.JSONObject

/** 펫 한 마리 설정 */
data class PetSpec(val id: String, val name: String, val color: Int)

/** 설정값. API 키는 이 폰의 앱 전용 저장소에만 들어가요. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("pet", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString("api_key", "") ?: ""
        set(v) = sp.edit().putString("api_key", v.trim()).apply()

    var model: String
        get() = sp.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(v) = sp.edit().putString("model", v).apply()

    /** 스프라이트 한 칸 크기(dp). 모든 펫이 같이 써요. */
    var sizeDp: Float
        get() = sp.getFloat("size", 4f)
        set(v) = sp.edit().putFloat("size", v).apply()

    /** 장난감 공을 화면에 꺼내둘지 */
    var ballOut: Boolean
        get() = sp.getBoolean("ball", true)
        set(v) = sp.edit().putBoolean("ball", v).apply()

    /** 영화관 모드(다들 바닥에 모여 앉아 화면 보기) */
    var cinema: Boolean
        get() = sp.getBoolean("cinema", false)
        set(v) = sp.edit().putBoolean("cinema", v).apply()

    /** 화면 가장자리의 작은 메뉴 버튼 */
    var menuButton: Boolean
        get() = sp.getBoolean("menu_button", true)
        set(v) = sp.edit().putBoolean("menu_button", v).apply()

    /** 메뉴 버튼 자리: 왼쪽 벽인지, 높이(0 위 ~ 1 아래) */
    var menuLeft: Boolean
        get() = sp.getBoolean("menu_left", false)
        set(v) = sp.edit().putBoolean("menu_left", v).apply()
    var menuY: Float
        get() = sp.getFloat("menu_y", 0.42f)
        set(v) = sp.edit().putFloat("menu_y", v).apply()

    /** 펫 목록(최소 한 마리) */
    var pets: List<PetSpec>
        get() {
            val raw = sp.getString("pets", null)
            if (raw != null) {
                try {
                    val arr = JSONArray(raw)
                    val list = (0 until arr.length()).map {
                        val o = arr.getJSONObject(it)
                        PetSpec(o.getString("id"), o.optString("name").ifBlank { DEFAULT_NAME }, o.optInt("color", PetPalette.ORIGINAL))
                    }
                    if (list.isNotEmpty()) return list
                } catch (_: Exception) {
                }
            }
            // 예전 버전(한 마리)에서 넘어온 경우 이름을 이어받아요
            val legacy = (sp.getString("name", DEFAULT_NAME) ?: DEFAULT_NAME).ifBlank { DEFAULT_NAME }
            return listOf(PetSpec("p1", legacy, PetPalette.ORIGINAL))
        }
        set(v) {
            val arr = JSONArray()
            for (p in v) arr.put(JSONObject().put("id", p.id).put("name", p.name.trim().ifBlank { DEFAULT_NAME }).put("color", p.color))
            sp.edit().putString("pets", arr.toString()).apply()
        }

    companion object {
        const val DEFAULT_MODEL = "claude-opus-5-5"
        const val DEFAULT_NAME = "클로드"
        const val MAX_PETS = 6

        /** 새 펫 이름 후보 */
        val NAME_IDEAS = listOf("모모", "코코", "보리", "콩이", "두부", "망고", "호두", "구름")

        val MODELS = listOf(
            "claude-opus-5-5" to "Opus 5.5 · 가장 똑똑해요 (기본)",
            "claude-sonnet-5-5" to "Sonnet 5.5 · 빠르고 똑똑해요",
            "claude-haiku-5-5" to "Haiku 5.5 · 제일 빠르고 저렴해요",
        )
        val SIZES = listOf(3f to "작게", 4f to "보통", 5.5f to "크게")
    }
}

/** 받침에 따라 이/가, 은/는 같은 조사를 붙여요. */
fun String.josa(withBatchim: String, without: String): String {
    val last = lastOrNull() ?: return this + without
    if (last !in '가'..'힣') return this + without
    return this + if ((last - '가') % 28 != 0) withBatchim else without
}
