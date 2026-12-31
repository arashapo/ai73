package com.example.chatui.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chatui.AlphaCodeBridge
import com.example.chatui.ChatGPTPlanClient

private data class ChatMessage(val user: Boolean, val text: String)

@Composable
fun AppRoot(dark: Boolean = true) {
    ChatUITheme(dark) { ChatScreen() }
}

@Composable
fun ChatScreen() {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("در حال بررسی اتصال…") }
    var isChatGptConnected by remember { mutableStateOf(false) }
    val messages = remember { mutableStateListOf<ChatMessage>() }
    val chatListState = rememberLazyListState()
    val bridge = remember {
        AlphaCodeBridge(
            context = context,
            onState = { status = it },
            onBusy = { isBusy = it },
            onReply = { text, _ -> messages.add(ChatMessage(false, text)) }
        )
    }
    val chatGpt = remember {
        ChatGPTPlanClient(
            context = context,
            onStatus = { status = it },
            onReply = { text -> messages.add(ChatMessage(false, text)) },
            onBusy = { isBusy = it },
            onConnected = { isChatGptConnected = it }
        )
    }

    DisposableEffect(bridge, chatGpt) {
        onDispose {
            bridge.close()
            chatGpt.close()
        }
    }

    LaunchedEffect(Unit) {
        isChatGptConnected = chatGpt.isConnected()
        if (isChatGptConnected) status = "حساب ChatGPT متصل است."
        else bridge.connect()
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) chatListState.animateScrollToItem(messages.lastIndex)
    }

    val bg = Color(0xFF101116)
    val panel = Color(0xFF1D2029)
    val accent = Color(0xFF20C8E8)

    Column(
        Modifier.fillMaxSize().background(bg).statusBarsPadding()
            .navigationBarsPadding().imePadding().padding(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("ChatUI-A73", color = Color.White, fontSize = 21.sp, modifier = Modifier.weight(1f))
            Text(
                "ChatGPT", color = accent, fontSize = 14.sp,
                modifier = Modifier.clickable {
                    if (isChatGptConnected) chatGpt.disconnect()
                    else (context as? Activity)?.let { chatGpt.signIn(it) }
                }
            )
        }
        Text(status, color = accent, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
        HorizontalDivider(Modifier.padding(bottom = 10.dp), color = Color(0xFF343744))

        LazyColumn(
            state = chatListState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(messages) { msg ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = if (msg.user) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (msg.user) Color(0xFF263746) else panel,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Text(
                            msg.text, color = Color.White, fontSize = 15.sp, lineHeight = 23.sp,
                            modifier = Modifier.widthIn(max = 320.dp).padding(14.dp)
                        )
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("پیام خود را بنویسید…") },
                maxLines = 5,
                colors = fieldColors()
            )
            IconButton(
                onClick = {
                    if (isBusy) {
                        if (isChatGptConnected) chatGpt.cancel() else bridge.cancel()
                    } else {
                        val text = input.trim()
                        if (text.isNotEmpty()) {
                            messages.add(ChatMessage(true, text))
                            if (isChatGptConnected) chatGpt.sendPrompt(text)
                            else bridge.sendPrompt(text)
                            input = ""
                        }
                    }
                },
                enabled = isBusy || input.isNotBlank()
            ) {
                Icon(
                    imageVector = if (isBusy) Icons.Default.Close else Icons.Default.Send,
                    contentDescription = if (isBusy) "توقف عملیات" else "ارسال",
                    tint = if (isBusy) Color(0xFFFF6B6B) else accent
                )
            }
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
    focusedBorderColor = Color(0xFF20C8E8), unfocusedBorderColor = Color(0xFF454957),
    focusedLabelColor = Color(0xFF20C8E8), unfocusedLabelColor = Color.LightGray,
    cursorColor = Color(0xFF20C8E8)
)
