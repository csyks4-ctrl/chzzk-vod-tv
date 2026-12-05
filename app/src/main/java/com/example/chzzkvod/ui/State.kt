package com.example.chzzkvod.ui

import android.webkit.CookieManager
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.chzzkvod.Graph
import com.example.chzzkvod.core.ChannelInfo
import com.example.chzzkvod.core.UserStatus
import com.example.chzzkvod.core.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 홈 화면(팔로잉 / 채널 검색 / 영상 검색) 상태. 다른 화면에 다녀와도 유지된다. */
class HomeState(private val scope: CoroutineScope) {
    var loggedIn by mutableStateOf(Graph.session.hasSession)
    var nickname by mutableStateOf<String?>(null)

    /** 0 = 팔로잉, 1 = 채널 검색, 2 = 영상 검색 */
    var tab by mutableIntStateOf(if (Graph.session.hasSession) 0 else 1)

    var followings by mutableStateOf<List<ChannelInfo>?>(null)
    var followingsLoading by mutableStateOf(false)
    var followingsError by mutableStateOf<String?>(null)

    var channelQuery by mutableStateOf("")
    var channelResults by mutableStateOf<List<ChannelInfo>?>(null)
    var videoQuery by mutableStateOf("")
    var videoResults by mutableStateOf<List<VideoItem>?>(null)
    var searching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)

    val gridStates = arrayOf(LazyGridState(), LazyGridState(), LazyGridState())

    /** 탭별로 마지막에 포커스가 있던 카드의 키 (돌아왔을 때 복원용) */
    val lastFocus = arrayOfNulls<String>(3)

    private var searchGen = 0

    /** 저장된 로그인 쿠키가 아직 유효한지 서버에 확인 */
    fun refreshLogin() {
        if (!Graph.session.hasSession) {
            loggedIn = false
            return
        }
        scope.launch {
            val st = try {
                withContext(Dispatchers.IO) { Graph.api.userStatus() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null // 네트워크 오류 등: 기존 상태 유지
            } ?: return@launch
            if (st.loggedIn) {
                loggedIn = true
                nickname = st.nickname
                if (followings == null) loadFollowings()
            } else {
                clearLogin()
            }
        }
    }

    fun onLoggedIn(st: UserStatus) {
        loggedIn = true
        nickname = st.nickname
        tab = 0
        followings = null
        loadFollowings()
    }

    fun logout() {
        try {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        } catch (e: Exception) {
            // WebView 가 없는 기기 등: 무시
        }
        clearLogin()
    }

    private fun clearLogin() {
        Graph.session.clear()
        loggedIn = false
        nickname = null
        followings = null
        followingsError = null
        if (tab == 0) tab = 1
    }

    fun loadFollowings() {
        if (followingsLoading) return
        followingsLoading = true
        followingsError = null
        scope.launch {
            try {
                followings = withContext(Dispatchers.IO) { Graph.api.followings() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                followingsError = e.message ?: "팔로잉 목록을 불러오지 못했어요"
            } finally {
                followingsLoading = false
            }
        }
    }

    fun searchChannels(q: String) {
        channelQuery = q
        runSearch(q) {
            val r = withContext(Dispatchers.IO) { Graph.api.searchChannels(q) }
            channelResults = r
        }
    }

    fun searchVideos(q: String) {
        videoQuery = q
        runSearch(q) {
            val r = withContext(Dispatchers.IO) { Graph.api.searchVideos(q) }
            videoResults = r
        }
    }

    private fun runSearch(q: String, block: suspend () -> Unit) {
        if (q.isBlank()) return
        val gen = ++searchGen
        searching = true
        searchError = null
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (gen == searchGen) searchError = e.message ?: "검색에 실패했어요"
            } finally {
                if (gen == searchGen) searching = false
            }
        }
    }
}

enum class VodFilter(val label: String, val param: String) {
    ALL("전체", ""),
    REPLAY("다시보기", "REPLAY"),
}

/** 채널 화면(다시보기 목록) 상태. 플레이어에 다녀와도 스크롤/목록이 유지된다. */
class ChannelState(
    val channelId: String,
    val channelName: String,
    val channelImage: String?,
    private val scope: CoroutineScope,
) {
    var items by mutableStateOf<List<VideoItem>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var filter by mutableStateOf(VodFilter.ALL)
        private set

    val gridState = LazyGridState()
    var lastFocusedNo: Long? = null

    private var started = false
    private var nextPage = 0
    private var totalPages = Int.MAX_VALUE
    private var gen = 0

    fun start() {
        if (started) return
        started = true
        loadMore()
    }

    fun selectFilter(f: VodFilter) {
        if (f == filter) return
        filter = f
        gen++
        items = emptyList()
        nextPage = 0
        totalPages = Int.MAX_VALUE
        error = null
        loading = false
        lastFocusedNo = null
        loadMore()
    }

    fun retry() {
        error = null
        loadMore()
    }

    fun loadMore() {
        if (loading || error != null || nextPage >= totalPages) return
        loading = true
        val myGen = gen
        val page = nextPage
        val type = filter.param
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { Graph.api.channelVideos(channelId, page, 24, type) }
                if (myGen == gen) {
                    val have = items.mapTo(HashSet()) { it.videoNo }
                    val fresh = r.items
                        .filter { it.videoNo !in have }
                        .map { it.copy(channelId = it.channelId ?: channelId, channelName = it.channelName ?: channelName) }
                    items = items + fresh
                    nextPage = page + 1
                    totalPages = if (r.items.isEmpty()) nextPage else r.totalPages
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (myGen == gen) error = e.message ?: "불러오지 못했어요"
            } finally {
                if (myGen == gen) loading = false
            }
        }
    }
}
