package com.example.chzzkvod.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.Surface
import com.example.chzzkvod.core.ChannelInfo
import com.example.chzzkvod.core.VideoItem
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    state: HomeState,
    onOpenChannel: (ChannelInfo) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onLogin: () -> Unit,
) {
    val firstTabFocus = remember { FocusRequester() }
    val restorer = remember { FocusRequester() }
    var showSearch by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 28.dp),
    ) {
        // 상단 제목 + 로그인 상태
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "치지직 다시보기",
                color = Accent,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = if (state.loggedIn) "● ${state.nickname ?: "로그인됨"}" else "로그인 안 됨",
                color = if (state.loggedIn) Accent else TextSub,
                fontSize = 16.sp,
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        // 탭 버튼들
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton(
                text = "팔로잉",
                selected = state.tab == 0,
                onClick = { state.tab = 0 },
                focusRequester = firstTabFocus,
            )
            TvButton(text = "채널 검색", selected = state.tab == 1, onClick = { state.tab = 1 })
            TvButton(text = "영상 검색", selected = state.tab == 2, onClick = { state.tab = 2 })
            TvButton(
                text = if (state.loggedIn) "로그아웃" else "QR 로그인",
                onClick = { if (state.loggedIn) state.logout() else onLogin() },
            )
        }
        Spacer(modifier = Modifier.height(12.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (state.tab) {
                0 -> FollowingsTab(state, restorer, onOpenChannel, onLogin)
                1 -> ChannelSearchTab(state, restorer, onOpenChannel) { showSearch = true }
                else -> VideoSearchTab(state, restorer, onOpenVideo) { showSearch = true }
            }
        }
    }

    if (showSearch) {
        SearchDialog(
            initial = if (state.tab == 2) state.videoQuery else state.channelQuery,
            title = if (state.tab == 2) "영상 제목 검색" else "채널 이름 검색",
            onSubmit = { q ->
                showSearch = false
                if (q.isNotBlank()) {
                    state.lastFocus[state.tab] = null
                    if (state.tab == 2) state.searchVideos(q) else state.searchChannels(q)
                }
            },
            onDismiss = { showSearch = false },
        )
    }

    // 처음 들어올 때: 이전에 보던 카드가 있으면 거기로, 없으면 첫 탭 버튼으로 포커스
    LaunchedEffect(Unit) {
        delay(250)
        if (!restorer.tryRequestFocus()) firstTabFocus.tryRequestFocus()
    }
}

@Composable
private fun FollowingsTab(
    state: HomeState,
    restorer: FocusRequester,
    onOpenChannel: (ChannelInfo) -> Unit,
    onLogin: () -> Unit,
) {
    val list = state.followings
    when {
        !state.loggedIn -> CenterMessage("네이버 로그인을 하면 팔로우한 채널을 볼 수 있어요") {
            Spacer(modifier = Modifier.height(16.dp))
            TvButton(text = "QR 로그인", onClick = onLogin)
        }
        list == null && state.followingsError != null -> CenterMessage(state.followingsError ?: "") {
            Spacer(modifier = Modifier.height(16.dp))
            TvButton(text = "다시 시도", onClick = { state.loadFollowings() })
        }
        list == null -> CenterMessage("팔로잉 채널 불러오는 중…")
        list.isEmpty() -> CenterMessage("팔로우한 채널이 없어요")
        else -> ChannelGrid(list, state, 0, restorer, onOpenChannel)
    }
}

@Composable
private fun ChannelSearchTab(
    state: HomeState,
    restorer: FocusRequester,
    onOpenChannel: (ChannelInfo) -> Unit,
    onOpenSearch: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TvButton(
            text = if (state.channelQuery.isBlank()) "채널 이름 입력 (OK 버튼)" else "검색어: ${state.channelQuery}  (눌러서 변경)",
            onClick = onOpenSearch,
        )
        Spacer(modifier = Modifier.height(8.dp))
        val results = state.channelResults
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.searching -> CenterMessage("검색 중…")
                state.searchError != null -> CenterMessage(state.searchError ?: "")
                results == null -> CenterMessage("스트리머 이름을 검색해 보세요")
                results.isEmpty() -> CenterMessage("검색 결과가 없어요")
                else -> ChannelGrid(results, state, 1, restorer, onOpenChannel)
            }
        }
    }
}

@Composable
private fun VideoSearchTab(
    state: HomeState,
    restorer: FocusRequester,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenSearch: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TvButton(
            text = if (state.videoQuery.isBlank()) "영상 제목 입력 (OK 버튼)" else "검색어: ${state.videoQuery}  (눌러서 변경)",
            onClick = onOpenSearch,
        )
        Spacer(modifier = Modifier.height(8.dp))
        val results = state.videoResults
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.searching -> CenterMessage("검색 중…")
                state.searchError != null -> CenterMessage(state.searchError ?: "")
                results == null -> CenterMessage("영상 제목으로 다시보기를 검색해 보세요")
                results.isEmpty() -> CenterMessage("검색 결과가 없어요")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(240.dp),
                    state = state.gridStates[2],
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(results, key = { it.videoNo }) { v ->
                        val key = "v${v.videoNo}"
                        VideoCard(
                            video = v,
                            showChannel = true,
                            onClick = { onOpenVideo(v) },
                            focusRequester = if (state.lastFocus[2] == key) restorer else null,
                            onFocused = { state.lastFocus[2] = key },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelGrid(
    channels: List<ChannelInfo>,
    state: HomeState,
    tab: Int,
    restorer: FocusRequester,
    onOpen: (ChannelInfo) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(190.dp),
        state = state.gridStates[tab],
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(channels, key = { it.channelId }) { ch ->
            ChannelCard(
                channel = ch,
                onClick = { onOpen(ch) },
                focusRequester = if (state.lastFocus[tab] == ch.channelId) restorer else null,
                onFocused = { state.lastFocus[tab] = ch.channelId },
            )
        }
    }
}

/** TV 에서는 입력창이 포커스만 받아도 키보드가 뜨는 게 불편해서, 별도 대화상자에서만 입력받는다. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SearchDialog(
    initial: String,
    title: String,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val inputFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFF1E1E24)) {
            Column(
                modifier = Modifier
                    .padding(28.dp)
                    .widthIn(min = 520.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(text = title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(inputFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit(text.trim()) }),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton(text = "검색", onClick = { onSubmit(text.trim()) })
                    TvButton(text = "취소", onClick = onDismiss)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(200)
        if (inputFocus.tryRequestFocus()) keyboard?.show()
    }
}
