package com.example.chzzkvod.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.example.chzzkvod.core.VideoItem

sealed interface Screen {
    data object Home : Screen
    class Channel(val state: ChannelState) : Screen
    class Player(val video: VideoItem) : Screen
    data object Login : Screen
}

@Composable
fun AppRoot() {
    val scope = rememberCoroutineScope()
    val home = remember { HomeState(scope) }
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }

    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    BackHandler(enabled = stack.size > 1) { pop() }

    LaunchedEffect(Unit) { home.refreshLogin() }

    Box(modifier = Modifier.fillMaxSize()) {
        when (val top = stack.last()) {
            is Screen.Home -> HomeScreen(
                state = home,
                onOpenChannel = { ch ->
                    stack.add(Screen.Channel(ChannelState(ch.channelId, ch.name, ch.imageUrl, scope)))
                },
                onOpenVideo = { v -> stack.add(Screen.Player(v)) },
                onLogin = { stack.add(Screen.Login) },
            )
            is Screen.Channel -> ChannelScreen(
                state = top.state,
                onOpenVideo = { v -> stack.add(Screen.Player(v)) },
            )
            is Screen.Player -> PlayerScreen(video = top.video, onExit = { pop() })
            is Screen.Login -> LoginScreen(
                onSuccess = { st ->
                    home.onLoggedIn(st)
                    pop()
                },
                onCancel = { pop() },
            )
        }
    }
}
