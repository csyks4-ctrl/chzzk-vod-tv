package com.example.chzzkvod.core

data class ChannelInfo(
    val channelId: String,
    val name: String,
    val imageUrl: String?,
    val verified: Boolean = false,
    val followerCount: Long? = null,
)

data class VideoItem(
    val videoNo: Long,
    val title: String,
    val thumbnailUrl: String?,
    val durationSec: Long,
    val publishDateMs: Long?,
    val videoType: String?,
    val adult: Boolean,
    val channelId: String?,
    val channelName: String?,
    val categoryName: String?,
    val readCount: Long?,
)

data class VideoPage(
    val items: List<VideoItem>,
    /** 0부터 시작하는 현재 페이지 */
    val page: Int,
    val totalPages: Int,
)

data class UserStatus(
    val loggedIn: Boolean,
    val nickname: String?,
)

data class PlaybackSource(
    val url: String,
    val kind: Kind,
    val title: String,
    val durationSec: Long,
) {
    enum class Kind { HLS, DASH }
}
