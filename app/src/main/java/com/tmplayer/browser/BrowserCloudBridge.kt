package com.tmplayer.browser

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.Td
import com.tmplayer.data.TelegramBackupManager
import com.tmplayer.data.valueOrNull
import com.tmplayer.movie.CloudDestination
import com.tmplayer.movie.MovieCloudDownloader
import com.tmplayer.movie.MovieStore
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputMessageText
import dev.g000sha256.tdl.dto.LinkPreviewOptions
import dev.g000sha256.tdl.dto.MessageSendOptions
import dev.g000sha256.tdl.dto.MessageTopicForum
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Cầu nối kéo video từ trình duyệt Browser về Telegram Cloud (MovieBox Bot)
 * hoặc gửi thẳng vào Saved Messages qua TDLib.
 */
object BrowserCloudBridge {

    suspend fun pullVideoToCloud(
        context: Context,
        video: DetectedBrowserVideo,
        customTitle: String,
        destination: CloudDestination,
        selectedBot: String,
        pullFormat: String
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val title = customTitle.ifBlank { video.title }.ifBlank { "Browser Video" }
        val referer = video.referer.ifBlank { video.pageUrl }
        val bot = selectedBot.ifBlank { MovieCloudDownloader.BOT_1 }
        val botTag = "@$bot"
        val tags = listOf("#Browser", "#${video.formatBadge}")

        val jsonBody = JSONObject().apply {
            put("stream_url", video.url)
            if (referer.isNotBlank()) put("referer", referer)
            put("title", title)
            if (video.userAgent.isNotBlank()) put("user_agent", video.userAgent)
            if (video.cookies.isNotBlank()) put("cookies", video.cookies)
            put("dest", destination.chatId)
            if (destination.topicId > 0) put("topic", destination.topicId)
            put("tags", JSONArray(tags))
        }

        val cmd = if (pullFormat == "json") {
            "/pull_json$botTag\n${jsonBody.toString(2)}"
        } else {
            buildString {
                append("/pull$botTag ${video.url}")
                append(" title=\"${title.replace("\"", "")}\"")
                if (referer.isNotBlank()) append(" ref=\"$referer\"")
                append(" dest=\"${destination.chatId}\"")
                if (destination.topicId > 0) append(" topic=\"${destination.topicId}\"")
                append(" tag=\"${tags.joinToString(" ")}\"")
            }
        }

        var sentViaTdlib = false
        var sentViaBotApi = false

        try {
            val td = Td.client
            td.getChat(MovieCloudDownloader.BOT_COMMAND_CHAT_ID)
            val content = InputMessageText(
                FormattedText(cmd, emptyArray()),
                LinkPreviewOptions(true, "", false, false, false),
                false
            )
            val options = MessageSendOptions(null, false, false, false, false, 0L, false, null, 0L, 0, false)
            val topicForum = MessageTopicForum(MovieCloudDownloader.BOT_COMMAND_TOPIC_ID)
            var res = td.sendMessage(MovieCloudDownloader.BOT_COMMAND_CHAT_ID, topicForum, null, options, null, content)
            if (res.valueOrNull == null) {
                res = td.sendMessage(MovieCloudDownloader.BOT_COMMAND_CHAT_ID, null, null, options, null, content)
            }
            if (res.valueOrNull != null) sentViaTdlib = true
        } catch (_: Exception) {}

        try {
            val text = "🌐 <b>[MWPlayer Browser] Yêu cầu kéo video về Tele Cloud</b>\n" +
                "📌 <b>Tiêu đề:</b> $title\n" +
                "🎬 <b>Định dạng:</b> ${video.formatBadge}\n" +
                "📂 <b>Đích đến:</b> ${destination.displayLabel}\n" +
                "🤖 <b>Bot kéo:</b> <code>@$bot</code>\n" +
                if (pullFormat == "json") {
                    "<pre><code class=\"language-json\">$cmd</code></pre>\n"
                } else {
                    "<code>$cmd</code>\n"
                }

            val url = URL("https://api.telegram.org/bot${MovieCloudDownloader.BOT_TOKEN}/sendMessage")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            conn.doOutput = true
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            val postData = buildString {
                append("chat_id=${MovieCloudDownloader.BOT_COMMAND_CHAT_ID}")
                append("&message_thread_id=${MovieCloudDownloader.BOT_COMMAND_TOPIC_ID}")
                append("&parse_mode=HTML")
                append("&text=").append(URLEncoder.encode(text, "UTF-8"))
            }
            conn.outputStream.use { it.write(postData.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode in 200..299) sentViaBotApi = true
            conn.disconnect()
        } catch (_: Exception) {}

        runCatching {
            val conn = URL("http://127.0.0.1:8088/api/external/download").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.doOutput = true
            conn.connectTimeout = 1_500
            conn.readTimeout = 2_000
            conn.outputStream.use { it.write(jsonBody.toString().toByteArray(Charsets.UTF_8)) }
            conn.responseCode
            conn.disconnect()
        }

        val ok = sentViaTdlib || sentViaBotApi
        val msg = if (ok) {
            "☁️ Đã gửi lệnh kéo \"$title\" về ${destination.displayLabel} qua @$bot!"
        } else {
            "❌ Không thể kết nối Telegram. Kiểm tra mạng hoặc đăng nhập Telegram!"
        }
        withContext(Dispatchers.Main) {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
        ok to msg
    }

    suspend fun sendToSavedMessages(
        context: Context,
        video: DetectedBrowserVideo,
        customTitle: String,
        localFilePath: String = ""
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val chatId = TelegramBackupManager.getSavedMessagesChatId()
        if (chatId == null) {
            val msg = "Chưa đăng nhập Telegram để gửi vào Saved Messages"
            withContext(Dispatchers.Main) { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
            return@withContext false to msg
        }

        val title = customTitle.ifBlank { video.title }.ifBlank { "Browser Video" }
        val localFile = localFilePath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() && it.length() > 0 }
        val res = if (localFile != null) {
            val doc = InputDocument(
                document = InputFileLocal(localFile.absolutePath),
                thumbnail = null,
                disableContentTypeDetection = false
            )
            val caption = FormattedText("$title\n${video.pageUrl}".trim(), emptyArray())
            Td.client.sendMessage(
                chatId = chatId,
                topicId = null,
                replyTo = null,
                options = null,
                replyMarkup = null,
                inputMessageContent = InputMessageDocument(doc, caption)
            )
        } else {
            val body = buildString {
                append("🎬 $title\n")
                append("🔗 Stream: ${video.url}\n")
                if (video.pageUrl.isNotBlank()) append("🌐 Trang: ${video.pageUrl}\n")
                if (video.referer.isNotBlank()) append("📎 Referer: ${video.referer}")
            }
            Td.client.sendMessage(
                chatId = chatId,
                topicId = null,
                replyTo = null,
                options = null,
                replyMarkup = null,
                inputMessageContent = InputMessageText(
                    FormattedText(body, emptyArray()),
                    LinkPreviewOptions(true, "", false, false, false),
                    false
                )
            )
        }

        val ok = res.valueOrNull != null
        val msg = if (ok) {
            if (localFile != null) "📤 Đã gửi file video vào Saved Messages!" else "📩 Đã lưu link video vào Saved Messages!"
        } else {
            "❌ Gửi vào Saved Messages thất bại"
        }
        withContext(Dispatchers.Main) { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
        ok to msg
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserCloudPullSheet(
    context: Context,
    video: DetectedBrowserVideo,
    localFilePath: String = "",
    onDismiss: () -> Unit
) {
    LaunchedEffect(Unit) { MovieStore.init(context) }
    val scope = rememberCoroutineScope()
    val currentDest by MovieStore.cloudDestinationFlow.collectAsState()
    val savedBot by MovieStore.selectedBotFlow.collectAsState()
    val savedFormat by MovieStore.pullFormatFlow.collectAsState()

    var titleText by remember(video.url) {
        mutableStateOf(video.title.ifBlank { "Browser Video (${video.formatBadge})" })
    }
    var selectedBot by remember(savedBot) { mutableStateOf(savedBot) }
    var selectedFormat by remember(savedFormat) { mutableStateOf(savedFormat) }
    var isSending by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Tone.surface,
        contentColor = Tone.text
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "☁️ Kéo video về Telegram",
                    color = Tone.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Tone.accent.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(video.formatBadge, color = Tone.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Editable title
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Tên video:", color = Tone.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Tone.surfaceHigh)
                        .border(0.6.dp, Tone.outline.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = titleText,
                        onValueChange = { titleText = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Tone.text, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        cursorBrush = SolidColor(Tone.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Text(
                text = "Đích Cloud: ${currentDest.displayLabel}",
                color = Tone.muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Bot selector
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val isBot1 = selectedBot == MovieCloudDownloader.BOT_1
                val isBot2 = selectedBot == MovieCloudDownloader.BOT_2
                listOf(
                    Triple(MovieCloudDownloader.BOT_1, "Bot 1 (Chính)", isBot1),
                    Triple(MovieCloudDownloader.BOT_2, "Bot 2 (Laptop)", isBot2)
                ).forEach { (botId, label, active) ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) Tone.accent.copy(alpha = 0.18f) else Tone.surfaceHigh)
                            .border(if (active) 1.4.dp else 0.5.dp, if (active) Tone.accent else Tone.outline.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                            .clickable {
                                selectedBot = botId
                                MovieStore.setSelectedBot(context, botId)
                            }
                            .padding(10.dp)
                    ) {
                        Column {
                            Text(label, color = if (active) Tone.accent else Tone.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("@$botId", color = Tone.muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // Format selector
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("token" to "⚡ Token /pull", "json" to "📦 JSON Block").forEach { (fmt, label) ->
                    val active = selectedFormat == fmt
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) Tone.accent.copy(alpha = 0.18f) else Tone.surfaceHigh)
                            .border(if (active) 1.4.dp else 0.5.dp, if (active) Tone.accent else Tone.outline.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                            .clickable {
                                selectedFormat = fmt
                                MovieStore.setPullFormat(context, fmt)
                            }
                            .padding(10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, color = if (active) Tone.accent else Tone.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Pull to Cloud Bot button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Tone.accent)
                    .clickable(enabled = !isSending) {
                        isSending = true
                        scope.launch {
                            BrowserCloudBridge.pullVideoToCloud(
                                context = context,
                                video = video,
                                customTitle = titleText,
                                destination = currentDest,
                                selectedBot = selectedBot,
                                pullFormat = selectedFormat
                            )
                            isSending = false
                            onDismiss()
                        }
                    }
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(TmIcons.Download, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Kéo về Tele Cloud (@$selectedBot)", color = Color.Black, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                        Text("Gửi stream + referer để bot tải lên ${currentDest.displayLabel}", color = Color.Black.copy(alpha = 0.72f), fontSize = 11.sp)
                    }
                }
            }

            // Send directly to Saved Messages via TDLib
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Tone.surfaceHigh)
                    .border(0.6.dp, Tone.outline.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .clickable(enabled = !isSending) {
                        isSending = true
                        scope.launch {
                            BrowserCloudBridge.sendToSavedMessages(
                                context = context,
                                video = video,
                                customTitle = titleText,
                                localFilePath = localFilePath
                            )
                            isSending = false
                            onDismiss()
                        }
                    }
                    .padding(13.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(TmIcons.Bookmark, null, tint = Tone.accent, modifier = Modifier.size(18.dp))
                    Column {
                        Text(
                            text = if (localFilePath.isNotBlank()) "Gửi file đã tải vào Saved Messages" else "Lưu link stream vào Saved Messages",
                            color = Tone.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text("Gửi trực tiếp qua tài khoản Telegram đã đăng nhập", color = Tone.muted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}
