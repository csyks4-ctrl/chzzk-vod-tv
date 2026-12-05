package com.example.chzzkvod.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.example.chzzkvod.Graph
import com.example.chzzkvod.core.ChzzkApi
import com.example.chzzkvod.core.Format
import com.example.chzzkvod.core.PlaybackSource
import com.example.chzzkvod.core.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private sealed interface Load {
    data object Loading : Load
    class Ready(val source: PlaybackSource) : Load
    class Failed(val message: String) : Load
}

@Composable
fun PlayerScreen(video: VideoItem, onExit: () -> Unit) {
    var load by remember(video.videoNo) { mutableStateOf<Load>(Load.Loading) }

    LaunchedEffect(video.videoNo) {
        load = try {
            Load.Ready(withContext(Dispatchers.IO) { Graph.api.playbackSource(video.videoNo) })
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Load.Failed(e.message ?: "재생 정보를 불러오지 못했어요")
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when (val l = load) {
            is Load.Loading -> CenterMessage("재생 준비 중…")
            is Load.Failed -> {
                val focus = remember { FocusRequester() }
                CenterMessage(l.message) {
                    Spacer(modifier = Modifier.height(20.dp))
                    TvButton(text = "뒤로", onClick = onExit, focusRequester = focus)
                }
                LaunchedEffect(Unit) {
                    delay(200)
                    focus.tryRequestFocus()
                }
            }
            is Load.Ready -> PlayerContent(video, l.source, onExit)
        }
    }
}

private val SPEEDS = floatArrayOf(1f, 1.25f, 1.5f, 2f, 0.75f)

/** 1.0x / 1.25x / 1.5x / 2.0x / 0.75x */
private fun speedText(s: Float): String =
    if (s == s.toInt().toFloat()) "${s.toInt()}.0x" else "${s}x"

@OptIn(UnstableApi::class)
@Composable
private fun PlayerContent(video: VideoItem, source: PlaybackSource, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val resume = Graph.resume
    val exitNow by rememberUpdatedState(onExit)

    val exo = remember(source.url) {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(ChzzkApi.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
            .setDefaultRequestProperties(
                mapOf("Referer" to ChzzkApi.REFERER, "Origin" to ChzzkApi.ORIGIN),
            )
        val audio = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        val p = ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(http))
            .setAudioAttributes(audio, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        val mime = if (source.kind == PlaybackSource.Kind.DASH) MimeTypes.APPLICATION_MPD else MimeTypes.APPLICATION_M3U8
        p.setMediaItem(
            MediaItem.Builder().setUri(source.url).setMimeType(mime).build(),
            resume.startPosition(video.videoNo),
        )
        p.prepare()
        p.playWhenReady = true
        p
    }

    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(video.durationSec * 1000L) }
    var wantPlay by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var speedIndex by remember { mutableIntStateOf(0) }
    var overlayPing by remember { mutableIntStateOf(0) }
    var overlayVisible by remember { mutableStateOf(true) }
    var speedToastTick by remember { mutableIntStateOf(0) }
    var speedToastVisible by remember { mutableStateOf(false) }

    fun saveNow() {
        val d = exo.duration
        val dur = if (d == C.TIME_UNSET || d <= 0L) video.durationSec * 1000L else d
        val pos = exo.currentPosition
        if (dur > 0L && pos > 0L) resume.save(video.videoNo, pos, dur)
    }

    fun ping() {
        overlayPing++
    }

    // 플레이어 이벤트
    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_ENDED) exitNow()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                wantPlay = playWhenReady
            }

            override fun onPlayerError(e: PlaybackException) {
                val detail = e.cause?.message?.take(80)
                error = "재생 오류 (${e.errorCodeName})" + if (detail != null) "\n$detail" else ""
            }
        }
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            saveNow()
            exo.release()
        }
    }

    // 앱이 백그라운드로 가면 일시정지 + 위치 저장
    val lifecycle = (ctx as? LifecycleOwner)?.lifecycle
    DisposableEffect(exo, lifecycle) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                saveNow()
                exo.pause()
            }
        }
        lifecycle?.addObserver(obs)
        onDispose { lifecycle?.removeObserver(obs) }
    }

    // 재생 위치 갱신 + 5초마다 이어보기 저장
    LaunchedEffect(exo) {
        var tick = 0
        while (true) {
            positionMs = exo.currentPosition.coerceAtLeast(0L)
            val d = exo.duration
            if (d != C.TIME_UNSET && d > 0L) durationMs = d
            tick++
            if (tick % 10 == 0) saveNow()
            delay(500)
        }
    }

    // 조작 후 4초 뒤 오버레이 숨김 (일시정지 중이면 계속 표시)
    LaunchedEffect(overlayPing) {
        overlayVisible = true
        delay(4000)
        if (exo.playWhenReady) overlayVisible = false
    }

    // 배속을 바꿨을 때 잠깐 보여주는 안내
    LaunchedEffect(speedToastTick) {
        if (speedToastTick > 0) {
            speedToastVisible = true
            delay(2000)
            speedToastVisible = false
        }
    }

    fun seekBy(sign: Int, repeat: Int) {
        if (repeat != 0 && repeat % 4 != 0) return
        val step = when {
            repeat == 0 -> 10_000L
            repeat < 20 -> 30_000L
            else -> 60_000L
        }
        val d = exo.duration
        var target = (exo.currentPosition + sign * step).coerceAtLeast(0L)
        if (d != C.TIME_UNSET) target = target.coerceAtMost(d)
        exo.seekTo(target)
        positionMs = target
        ping()
    }

    fun togglePlay() {
        if (error != null) {
            error = null
            exo.prepare()
            exo.play()
        } else if (exo.playWhenReady) {
            exo.pause()
        } else {
            exo.play()
        }
        ping()
    }

    fun cycleSpeed() {
        speedIndex = (speedIndex + 1) % SPEEDS.size
        exo.setPlaybackSpeed(SPEEDS[speedIndex])
        speedToastTick++
        ping()
    }

    fun onKey(ev: KeyEvent): Boolean {
        val down = ev.type == KeyEventType.KeyDown
        val repeat = ev.nativeKeyEvent.repeatCount
        return when (ev.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause, Key.Spacebar -> {
                if (down && repeat == 0) togglePlay()
                true
            }
            Key.MediaPlay -> {
                if (down) {
                    exo.play()
                    ping()
                }
                true
            }
            Key.MediaPause -> {
                if (down) {
                    exo.pause()
                    ping()
                }
                true
            }
            Key.DirectionLeft, Key.MediaRewind -> {
                if (down) seekBy(-1, repeat)
                true
            }
            Key.DirectionRight, Key.MediaFastForward -> {
                if (down) seekBy(1, repeat)
                true
            }
            Key.DirectionUp -> {
                if (down && repeat == 0) cycleSpeed()
                true
            }
            Key.DirectionDown -> {
                if (down && repeat == 0) {
                    if (overlayVisible) overlayVisible = false else ping()
                }
                true
            }
            else -> false
        }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(100)
        focus.tryRequestFocus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { onKey(it) }
            .focusRequester(focus)
            .focusable(),
    ) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    player = exo
                    keepScreenOn = true
                    isFocusable = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        val showUi = overlayVisible || !wantPlay || error != null

        if (showUi) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .padding(horizontal = 48.dp, vertical = 24.dp),
            ) {
                Column {
                    Text(
                        text = video.title,
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val sub = listOfNotNull(video.channelName, Format.date(video.publishDateMs)).joinToString(" · ")
                    if (sub.isNotBlank()) {
                        Text(text = sub, color = Color(0xFFCCCCD2), fontSize = 14.sp)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                    .padding(horizontal = 48.dp, vertical = 24.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = Format.durationMs(positionMs) + " / " + Format.durationMs(durationMs),
                        color = Color.White,
                        fontSize = 18.sp,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = speedText(SPEEDS[speedIndex]),
                        color = if (SPEEDS[speedIndex] == 1f) Color(0xFFCCCCD2) else Accent,
                        fontSize = 16.sp,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = {
                        if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = Accent,
                    trackColor = Color(0x55FFFFFF),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "← → 10초 이동 (길게 누르면 빠르게)   OK 재생/일시정지   ↑ 배속   ↓ 정보 숨기기   BACK 나가기",
                    color = Color(0xFFAAAAB2),
                    fontSize = 13.sp,
                )
            }
        }

        if (buffering && error == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Accent,
            )
        }
        if (!wantPlay && error == null && !buffering) {
            Text(
                text = "일시정지",
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0x99000000), RoundedCornerShape(12.dp))
                    .padding(horizontal = 28.dp, vertical = 14.dp),
            )
        }
        if (speedToastVisible && !showUi) {
            Text(
                text = "배속 " + speedText(SPEEDS[speedIndex]),
                color = Color.White,
                fontSize = 22.sp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(48.dp)
                    .background(Color(0x99000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        error?.let { msg ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xCC000000), RoundedCornerShape(12.dp))
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = msg, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center)
                Spacer(modifier = Modifier.height(10.dp))
                Text(text = "OK: 다시 시도   BACK: 나가기", color = TextSub, fontSize = 14.sp)
            }
        }
    }
}
