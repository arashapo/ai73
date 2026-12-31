package com.example.chatui.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.background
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
import androidx.core.content.ContextCompat
import com.example.chatui.AlphaCodeBridge
import com.example.chatui.ScreenCaptureService

private data class ChatMessage(val user: Boolean, val text: String)

@Composable
fun AppRoot(dark: Boolean = true, onScreenCaptureRequested: () -> Unit = {}) {
    ChatUITheme(dark) { ChatScreen(onScreenCaptureRequested) }
}

@Composable
fun ChatScreen(onScreenCaptureRequested: () -> Unit = {}) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("در حال بررسی Termux…") }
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

    DisposableEffect(bridge) { onDispose { bridge.close() } }

    DisposableEffect(context, bridge) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                val error = intent?.getStringExtra(ScreenCaptureService.EXTRA_ERROR)
                val text = intent?.getStringExtra(ScreenCaptureService.EXTRA_OCR_TEXT)
                if (!error.isNullOrBlank()) {
                    messages.add(ChatMessage(false, error))
                    status = "مشاهده صفحه ناموفق بود."
                } else if (!text.isNullOrBlank()) {
                    status = "متن صفحه استخراج شد؛ در حال تحلیل با AlphaCode…"
                    bridge.sendPrompt(
                        "متن استخراج‌شده از صفحه فعلی گوشی با OCR (ممکن است خطا داشته باشد):\n\n" +
                            text + "\n\nصفحه را بر اساس این متن توصیف و تحلیل کن. اگر متن برای نتیجه‌گیری کافی نیست، حدس نزن."
                    )
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver,
            IntentFilter(ScreenCaptureService.ACTION_CAPTURE_RESULT),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { try { context.unregisterReceiver(receiver) } catch (_: Exception) {} }
    }

    LaunchedEffect(Unit) { bridge.connect() }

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
            Text("AlphaCode", color = accent, fontSize = 14.sp)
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
                    if (isBusy) bridge.cancel()
                    else {
                        val text = input.trim()
                        if (text.isNotEmpty()) {
                            messages.add(ChatMessage(true, text))
                            val normalized = text.lowercase()
                                .replace('ي', 'ی').replace('ك', 'ک')
                                .replace('‌', ' ').replace(Regex("\\s+"), " ")
                            if (normalized in setOf(
                                    "صفحه را ببین", "صفحه رو ببین", "صفحه گوشی را ببین",
                                    "صفحه گوشیم رو ببین", "صفحه فعلی را ببین", "صفحه فعلی رو ببین"
                                )
                            ) {
                                status = "در انتظار اجازه اندروید برای مشاهده صفحه…"
                                onScreenCaptureRequested()
                            } else {
                                bridge.sendPrompt(text)
                            }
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
