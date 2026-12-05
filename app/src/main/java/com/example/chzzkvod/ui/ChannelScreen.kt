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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.chzzkvod.core.VideoItem
import kotlinx.coroutines.delay

@Composable
fun ChannelScreen(
    state: ChannelState,
    onOpenVideo: (VideoItem) -> Unit,
) {
    val restorer = remember { FocusRequester() }
    val firstItem = remember { FocusRequester() }
    var focusDone by remember { mutableStateOf(false) }
    val items = state.items

    // 처음 한 번 목록 불러오기 (플레이어에 다녀와도 중복 호출되지 않음)
    LaunchedEffect(state) { state.start() }

    // 목록 끝 근처까지 내려오면 다음 페이지 자동 로드
    LaunchedEffect(state) {
        snapshotFlow {
            (state.gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) to state.items.size
        }.collect { (last, size) ->
            if (size > 0 && last >= size - 8) state.loadMore()
        }
    }

    // 목록이 처음 나타나면 이전에 보던 카드(없으면 첫 카드)로 포커스
    LaunchedEffect(items.isNotEmpty()) {
        if (items.isNotEmpty() && !focusDone) {
            delay(150)
            if (!restorer.tryRequestFocus()) firstItem.tryRequestFocus()
            focusDone = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 28.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AsyncImage(
                model = state.channelImage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF2A2A30)),
            )
            Text(
                text = state.channelName,
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (state.loading && items.isNotEmpty()) {
                Text(text = "불러오는 중…", color = TextSub, fontSize = 14.sp)
            }
            for (f in VodFilter.values()) {
                TvButton(
                    text = f.label,
                    selected = state.filter == f,
                    onClick = { state.selectFilter(f) },
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                items.isEmpty() && state.loading -> CenterMessage("다시보기 목록 불러오는 중…")
                items.isEmpty() && state.error != null -> CenterMessage(state.error ?: "") {
                    Spacer(modifier = Modifier.height(16.dp))
                    TvButton(text = "다시 시도", onClick = { state.retry() })
                }
                items.isEmpty() -> CenterMessage("올라온 영상이 없어요")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(240.dp),
                    state = state.gridState,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(items, key = { _, v -> v.videoNo }) { index, v ->
                        val requester = when {
                            state.lastFocusedNo == v.videoNo -> restorer
                            index == 0 -> firstItem
                            else -> null
                        }
                        VideoCard(
                            video = v,
                            onClick = { onOpenVideo(v) },
                            focusRequester = requester,
                            onFocused = { state.lastFocusedNo = v.videoNo },
                        )
                    }
                }
            }
        }

        // 다음 페이지 로딩이 실패했을 때 (목록이 이미 있는 경우)
        if (items.isNotEmpty() && state.error != null) {
            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = state.error ?: "", color = TextSub, fontSize = 14.sp)
                TvButton(text = "다시 시도", onClick = { state.retry() })
            }
        }
    }
}
