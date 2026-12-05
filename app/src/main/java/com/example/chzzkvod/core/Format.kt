package com.example.chzzkvod.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object Format {

    /** 3661 -> "1:01:01", 59 -> "0:59" */
    fun duration(totalSec: Long): String {
        val s = totalSec.coerceAtLeast(0L)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.US, "%d:%02d", m, sec)
    }

    fun durationMs(ms: Long): String = duration(ms / 1000)

    /** 밀리초 타임스탬프 -> "2024.03.01" (한국 시간) */
    fun date(ms: Long?): String? {
        if (ms == null || ms <= 0L) return null
        val f = SimpleDateFormat("yyyy.MM.dd", Locale.KOREA)
        f.timeZone = TimeZone.getTimeZone("Asia/Seoul")
        return f.format(Date(ms))
    }

    /** 12345 -> "1.2만" */
    fun count(n: Long?): String? {
        if (n == null || n < 0) return null
        return when {
            n < 10_000L -> n.toString()
            n < 100_000_000L -> String.format(Locale.US, "%.1f만", n / 10_000.0)
            else -> String.format(Locale.US, "%.1f억", n / 100_000_000.0)
        }
    }
}
