package com.loosehands.pet

import android.content.Context

/** 설정값. API 키는 이 폰의 앱 전용 저장소에만 들어가요. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("pet", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString("api_key", "") ?: ""
        set(v) = sp.edit().putString("api_key", v.trim()).apply()

    var model: String
        get() = sp.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(v) = sp.edit().putString("model", v).apply()

    var petName: String
        get() = (sp.getString("name", DEFAULT_NAME) ?: DEFAULT_NAME).ifBlank { DEFAULT_NAME }
        set(v) = sp.edit().putString("name", v.trim()).apply()

    /** 스프라이트 한 칸 크기(dp) */
    var sizeDp: Float
        get() = sp.getFloat("size", 4f)
        set(v) = sp.edit().putFloat("size", v).apply()

    companion object {
        const val DEFAULT_MODEL = "claude-opus-5-5"
        const val DEFAULT_NAME = "클로드"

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
