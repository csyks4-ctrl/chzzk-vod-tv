package com.example.chzzkvod

import android.app.Application
import android.content.Context
import com.example.chzzkvod.core.ChzzkApi

class ChzzkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
    }
}

/** 앱 전체에서 같이 쓰는 객체들 (간단한 서비스 로케이터) */
object Graph {
    lateinit var session: SessionStore
        private set
    lateinit var resume: ResumeStore
        private set
    lateinit var api: ChzzkApi
        private set

    fun init(app: Application) {
        session = SessionStore(app)
        resume = ResumeStore(app)
        api = ChzzkApi(cookieProvider = { session.cookieHeader() })
    }
}

/** 네이버 로그인 쿠키(NID_AUT, NID_SES) 보관. 앱 전용 저장소(SharedPreferences)에만 저장됨. */
class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)

    private val auth: String? get() = prefs.getString("NID_AUT", null)
    private val ses: String? get() = prefs.getString("NID_SES", null)

    val hasSession: Boolean get() = cookieHeader() != null

    fun cookieHeader(): String? {
        val a = auth
        val s = ses
        return if (!a.isNullOrBlank() && !s.isNullOrBlank()) "NID_AUT=$a; NID_SES=$s" else null
    }

    fun save(nidAuth: String, nidSes: String) {
        prefs.edit().putString("NID_AUT", nidAuth).putString("NID_SES", nidSes).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}

/** 이어보기 위치 저장. 값 형식: "위치ms/길이ms/저장시각" */
class ResumeStore(context: Context) {
    private val prefs = context.getSharedPreferences("resume", Context.MODE_PRIVATE)

    private class Entry(val pos: Long, val dur: Long, val at: Long)

    private fun read(no: Long): Entry? = parse(prefs.getString("v$no", null))

    private fun parse(raw: String?): Entry? {
        if (raw == null) return null
        val parts = raw.split('/')
        if (parts.size < 2) return null
        val p = parts[0].toLongOrNull() ?: return null
        val d = parts[1].toLongOrNull() ?: return null
        val at = parts.getOrNull(2)?.toLongOrNull() ?: 0L
        return Entry(p, d, at)
    }

    /** 이어서 재생할 시작 위치(ms). 처음 15초 이내거나 거의 끝까지 본 영상은 0 */
    fun startPosition(no: Long): Long {
        val e = read(no) ?: return 0L
        if (e.pos < 15_000L) return 0L
        if (e.dur > 0 && e.pos > e.dur - 30_000L) return 0L
        return e.pos
    }

    /** 시청 진행률 0..1, 기록 없으면 null */
    fun fraction(no: Long): Float? {
        val e = read(no) ?: return null
        if (e.dur <= 0) return null
        return (e.pos.toFloat() / e.dur).coerceIn(0f, 1f)
    }

    fun save(no: Long, posMs: Long, durMs: Long) {
        val editor = prefs.edit()
        editor.putString("v$no", "$posMs/$durMs/${System.currentTimeMillis()}")
        editor.apply()
        prune()
    }

    private fun prune() {
        val all = prefs.all
        if (all.size <= 400) return
        val oldest = all.entries
            .map { it.key to (parse(it.value as? String)?.at ?: 0L) }
            .sortedBy { it.second }
            .take(100)
        val editor = prefs.edit()
        oldest.forEach { editor.remove(it.first) }
        editor.apply()
    }
}
