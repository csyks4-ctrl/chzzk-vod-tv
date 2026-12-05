package com.example.chzzkvod.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

class ChzzkApiException(
    message: String,
    val httpCode: Int = 0,
    val apiCode: Int = 0,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * 치지직 웹이 쓰는 비공식 API 클라이언트 (읽기 전용).
 * 네이버가 예고 없이 바꿀 수 있으니, 응답 해석은 최대한 느슨하게 했다.
 *
 * @param cookieProvider 로그인 쿠키("NID_AUT=...; NID_SES=...") 반환. 없으면 null.
 */
class ChzzkApi(
    private val cookieProvider: () -> String? = { null },
    private val apiBase: String = "https://api.chzzk.naver.com",
    private val commBase: String = "https://comm-api.game.naver.com",
    private val playbackBase: String = "https://apis.naver.com",
    /** 쿠키를 붙여도 되는 주소인지 (기본: https + naver.com 계열만) */
    private val cookieHostFilter: (URL) -> Boolean = { u ->
        u.protocol == "https" && (u.host == "naver.com" || u.host.endsWith(".naver.com"))
    },
) {
    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        const val REFERER = "https://chzzk.naver.com/"
        const val ORIGIN = "https://chzzk.naver.com"

        private val ID_REGEX = Regex("[A-Za-z0-9_-]{1,64}")

        fun fixUrl(u: String?): String? {
            if (u.isNullOrBlank()) return null
            return if (u.startsWith("http://")) "https://" + u.removePrefix("http://") else u
        }

        private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    }

    // ───────────────────────── 공개 API ─────────────────────────

    /** 현재 쿠키로 로그인된 상태인지 확인 */
    fun userStatus(): UserStatus {
        val c = getContent("$commBase/nng_main/v1/user/getUserStatus")
        return UserStatus(
            loggedIn = c?.bool("loggedIn") ?: false,
            nickname = c?.str("nickname"),
        )
    }

    fun searchChannels(keyword: String, offset: Int = 0, size: Int = 30): List<ChannelInfo> {
        val c = getContent("$apiBase/service/v1/search/channels?keyword=${enc(keyword)}&offset=$offset&size=$size")
        return collectChannels(c)
    }

    fun searchVideos(keyword: String, offset: Int = 0, size: Int = 30): List<VideoItem> {
        val c = getContent("$apiBase/service/v1/search/videos?keyword=${enc(keyword)}&offset=$offset&size=$size")
        return collectVideos(c)
    }

    /** 로그인 필요. 팔로우한 채널 목록 */
    fun followings(): List<ChannelInfo> {
        val urls = listOf(
            "$apiBase/service/v1/channels/followings?page=0&size=505",
            "$apiBase/service/v1/channels/followings",
        )
        var last: ChzzkApiException? = null
        for (u in urls) {
            try {
                return collectChannels(getContent(u))
            } catch (e: ChzzkApiException) {
                last = e
            }
        }
        throw last ?: ChzzkApiException("팔로잉 목록을 불러오지 못했습니다")
    }

    fun channel(channelId: String): ChannelInfo? {
        requireId(channelId)
        val c = getContent("$apiBase/service/v1/channels/$channelId") ?: return null
        val name = c.str("channelName") ?: return null
        return c.toChannel(c.str("channelId") ?: channelId, name)
    }

    /** @param videoType "" = 전체, "REPLAY" = 라이브 다시보기 */
    fun channelVideos(channelId: String, page: Int, size: Int = 24, videoType: String = ""): VideoPage {
        requireId(channelId)
        val q = "sortType=LATEST&pagingType=PAGE&page=$page&size=$size&videoType=${enc(videoType)}"
        val c = getContent("$apiBase/service/v1/channels/$channelId/videos?$q")
        val items = collectVideos(c)
        val total = c?.int("totalPages") ?: if (items.isEmpty()) page else page + 1
        return VideoPage(items = items, page = c?.int("page") ?: page, totalPages = total)
    }

    /** 영상 번호로 실제 재생 주소(HLS 또는 DASH)를 알아낸다. */
    fun playbackSource(videoNo: Long): PlaybackSource {
        val meta = getContent("$apiBase/service/v3/videos/$videoNo")
            ?: throw ChzzkApiException("영상 정보를 찾을 수 없습니다")
        val title = meta.str("videoTitle") ?: "영상 $videoNo"
        val duration = meta.long("duration") ?: 0L
        val vodStatus = meta.str("vodStatus")

        val hlsUrl = hlsPathFromRewindJson(meta.str("liveRewindPlaybackJson"))
        val videoId = meta.str("videoId")
        val inKey = meta.str("inKey")
        val dashUrls = if (!videoId.isNullOrBlank() && !inKey.isNullOrBlank()) {
            listOf("v1", "v2").map {
                "$playbackBase/neonplayer/vodplay/$it/playback/${enc(videoId)}" +
                    "?key=${enc(inKey)}&env=real&lc=ko_KR&cpl=ko_KR"
            }
        } else {
            emptyList()
        }

        fun hls() = hlsUrl?.let { PlaybackSource(it, PlaybackSource.Kind.HLS, title, duration) }
        fun dash(): PlaybackSource? {
            val ok = dashUrls.firstOrNull { probeManifest(it) }
            return ok?.let { PlaybackSource(it, PlaybackSource.Kind.DASH, title, duration) }
        }

        val found = if (vodStatus == "ABR_HLS") dash() ?: hls() else hls() ?: dash()
        if (found != null) return found

        // 확인(probe)은 실패했지만 DASH 후보가 있으면 플레이어에게 맡겨서 오류 내용을 보여준다.
        if (dashUrls.isNotEmpty()) {
            return PlaybackSource(dashUrls[0], PlaybackSource.Kind.DASH, title, duration)
        }
        if (meta.bool("adult") == true) {
            throw ChzzkApiException("연령 제한 영상입니다. 성인 인증된 네이버 계정으로 로그인해 주세요.")
        }
        throw ChzzkApiException("재생 정보를 받지 못했어요. (구독자 전용이거나 삭제된 영상일 수 있어요)")
    }

    // ───────────────────────── 내부 구현 ─────────────────────────

    private fun requireId(id: String) {
        if (!ID_REGEX.matches(id)) throw ChzzkApiException("잘못된 ID 입니다")
    }

    private fun probeManifest(url: String): Boolean = try {
        val body = httpGet(url, withCookie = true, accept = "application/dash+xml, */*")
        body.contains("<MPD", ignoreCase = true)
    } catch (e: ChzzkApiException) {
        false
    }

    private fun getContent(url: String): JObj? {
        val body = httpGet(url)
        val root = try {
            MiniJson.parse(body).asObj()
        } catch (e: IllegalArgumentException) {
            throw ChzzkApiException("응답을 해석할 수 없습니다", cause = e)
        } ?: throw ChzzkApiException("응답 형식이 올바르지 않습니다")
        val code = root.int("code")
        if (code != null && code != 200) {
            throw ChzzkApiException(root.str("message") ?: "API 오류($code)", apiCode = code)
        }
        return root.obj("content")
    }

    private fun httpGet(url: String, withCookie: Boolean = true, accept: String = "application/json, text/plain, */*"): String {
        val u = URI(url).toURL()
        val conn = u.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", accept)
            conn.setRequestProperty("Accept-Language", "ko-KR,ko;q=0.9,en;q=0.5")
            conn.setRequestProperty("Referer", REFERER)
            conn.setRequestProperty("Origin", ORIGIN)
            if (withCookie && cookieHostFilter(u)) {
                cookieProvider()?.takeIf { it.isNotBlank() }?.let { conn.setRequestProperty("Cookie", it) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            if (code !in 200..299) {
                val parsed = runCatching { MiniJson.parse(body).asObj() }.getOrNull()
                throw ChzzkApiException(
                    parsed?.str("message") ?: "서버 오류 (HTTP $code)",
                    httpCode = code,
                    apiCode = parsed?.int("code") ?: 0,
                )
            }
            return body
        } catch (e: ChzzkApiException) {
            throw e
        } catch (e: IOException) {
            throw ChzzkApiException("네트워크 오류: ${e.message ?: e.javaClass.simpleName}", cause = e)
        } finally {
            conn.disconnect()
        }
    }

    // ───────────────────────── 응답 해석 (테스트 가능하게 internal) ─────────────────────────

    internal fun collectChannels(content: Any?): List<ChannelInfo> {
        val out = ArrayList<ChannelInfo>()
        findChannels(content, out, HashSet())
        return out
    }

    internal fun collectVideos(content: Any?): List<VideoItem> {
        val out = ArrayList<VideoItem>()
        findVideos(content, null, out, HashSet())
        return out
    }

    private fun findChannels(node: Any?, out: MutableList<ChannelInfo>, seen: MutableSet<String>) {
        when (node) {
            is Map<*, *> -> {
                val o = node.asObj() ?: return
                val id = o.str("channelId")
                val name = o.str("channelName")
                if (!id.isNullOrBlank() && !name.isNullOrBlank()) {
                    if (seen.add(id)) out += o.toChannel(id, name)
                    return
                }
                for (v in o.values) findChannels(v, out, seen)
            }
            is List<*> -> for (v in node) findChannels(v, out, seen)
        }
    }

    private fun findVideos(node: Any?, ctx: JObj?, out: MutableList<VideoItem>, seen: MutableSet<Long>) {
        when (node) {
            is Map<*, *> -> {
                val o = node.asObj() ?: return
                val ch = o.obj("channel") ?: ctx
                val no = o.long("videoNo")
                val title = o.str("videoTitle")
                if (no != null && title != null) {
                    if (seen.add(no)) out += o.toVideo(no, title, ch)
                    return
                }
                for (v in o.values) findVideos(v, ch, out, seen)
            }
            is List<*> -> for (v in node) findVideos(v, ctx, out, seen)
        }
    }

    private fun JObj.toChannel(id: String, name: String) = ChannelInfo(
        channelId = id,
        name = name,
        imageUrl = fixUrl(str("channelImageUrl")),
        verified = bool("verifiedMark") ?: false,
        followerCount = long("followerCount"),
    )

    private fun JObj.toVideo(no: Long, title: String, ch: JObj?) = VideoItem(
        videoNo = no,
        title = title,
        thumbnailUrl = fixUrl(str("thumbnailImageUrl") ?: str("videoImageUrl")),
        durationSec = long("duration") ?: 0L,
        publishDateMs = long("publishDateAt"),
        videoType = str("videoType"),
        adult = bool("adult") ?: false,
        channelId = ch?.str("channelId") ?: str("channelId"),
        channelName = ch?.str("channelName"),
        categoryName = str("videoCategoryValue") ?: str("videoCategory"),
        readCount = long("readCount"),
    )

    internal fun hlsPathFromRewindJson(json: String?): String? {
        if (json.isNullOrBlank()) return null
        val root = runCatching { MiniJson.parse(json).asObj() }.getOrNull() ?: return null
        val entries = root.arr("media")?.mapNotNull { it.asObj() } ?: return null
        val pick = entries.firstOrNull {
            it.str("protocol").equals("HLS", ignoreCase = true) && !it.str("path").isNullOrBlank()
        } ?: entries.firstOrNull { !it.str("path").isNullOrBlank() }
        return pick?.str("path")
    }
}
