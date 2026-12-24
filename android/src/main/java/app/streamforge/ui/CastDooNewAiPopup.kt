package app.streamforge.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

// UI-only preview of a new AI assistant. Nothing here talks to a network or a model.
// Rename the assistant in one place:
private const val NewAiName = "CastDoo AI"
private const val NewAiModelLabel = "Preview"
private const val NewAiSampleUsage = 72 // sample value for the usage ring until real usage is wired in
private const val NewAiPreviewReply = "AI isn't connected yet. This is a preview of the interface."

private val AiBlack = Color(0xFF000000)
private val AiPanel = Color(0xFF1C1C1E)
private val AiPanelHigh = Color(0xFF2C2C2E)
private val AiText = Color(0xFFF2F2F7)
private val AiMuted = Color(0xFF8E8E93)
private val AiBlue = Color(0xFF4C8DFF)
private val AiGreen = Color(0xFF2FBF71)

private data class NewAiMessage(val fromUser: Boolean, val text: String)

private data class NewAiMenuItem(val label: String, val icon: ImageVector)

private val NewAiMenu = listOf(
    NewAiMenuItem("Projects", Icons.Outlined.FolderOpen),
    NewAiMenuItem("Usage & limits", Icons.Outlined.BarChart),
    NewAiMenuItem("Memory", Icons.Outlined.BookmarkBorder),
    NewAiMenuItem("Upcoming", Icons.Outlined.Schedule),
    NewAiMenuItem("Connections", Icons.Outlined.Link),
    NewAiMenuItem("Shared links", Icons.Outlined.Share),
    NewAiMenuItem("Tools", Icons.Outlined.Bolt),
)

@Composable
internal fun CastDooNewAiPopup(onDismiss: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val firstName = remember { CastDooMyProfile.name.trim().substringBefore(' ') }
    val initials = remember {
        CastDooMyProfile.name.trim().split(' ').filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.take(1).uppercase() }.ifBlank { "CD" }
    }
    val messages = remember { mutableStateListOf<NewAiMessage>() }
    val recents = remember { mutableStateListOf<String>() }
    var draft by remember { mutableStateOf("") }
    var drawerOpen by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(1800)
            toast = null
        }
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty()) return
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (messages.isEmpty()) recents.add(0, text.take(40))
        messages.add(NewAiMessage(true, text))
        messages.add(NewAiMessage(false, NewAiPreviewReply))
        draft = ""
    }

    fun newChat() {
        messages.clear()
        draft = ""
        drawerOpen = false
    }

    Dialog(
        onDismissRequest = { if (drawerOpen) drawerOpen = false else onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = true,
        ),
    ) {
        Surface(Modifier.fillMaxSize(), color = AiBlack) {
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Column(Modifier.fillMaxSize()) {
                    // Top bar
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RoundIconButton(Icons.Outlined.Menu, "Open menu") {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            drawerOpen = true
                        }
                        Column(
                            Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.size(64.dp).clip(CircleShape).background(AiPanel),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier.clip(RoundedCornerShape(50)).background(AiPanel)
                                    .clickable { toast = "Model picker is coming soon" }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text("$NewAiName $NewAiModelLabel", color = AiText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        UsageRing(NewAiSampleUsage) { toast = "Usage tracking is coming soon" }
                    }

                    // Conversation / greeting
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (messages.isEmpty()) {
                            val who = if (firstName.isBlank()) "Hey there." else "Hey, $firstName."
                            Text(
                                "$who\nWhat are we working on?",
                                modifier = Modifier.align(Alignment.Center).padding(horizontal = 36.dp),
                                color = AiMuted,
                                fontSize = 24.sp,
                                lineHeight = 31.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(messages) { m -> MessageBubble(m) }
                            }
                        }
                    }

                    // Composer
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(AiPanel)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).background(AiPanelHigh)
                                    .clickable { toast = "Attachments are coming soon" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Add", tint = AiText, modifier = Modifier.size(22.dp))
                            }
                            Box(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 9.dp)) {
                                if (draft.isEmpty()) {
                                    Text("Ask $NewAiName", color = AiMuted, fontSize = 16.sp)
                                }
                                BasicTextField(
                                    value = draft,
                                    onValueChange = { draft = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    textStyle = TextStyle(color = AiText, fontSize = 16.sp),
                                    cursorBrush = SolidColor(AiBlue),
                                    maxLines = 5,
                                )
                            }
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).clickable { toast = "Reasoning level is coming soon" },
                                contentAlignment = Alignment.Center,
                            ) { GaugeGlyph() }
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).clickable { toast = "Voice input is coming soon" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Mic, contentDescription = "Voice", tint = AiText, modifier = Modifier.size(22.dp))
                            }
                            val canSend = draft.isNotBlank()
                            Box(
                                Modifier.padding(start = 2.dp).size(40.dp).clip(CircleShape)
                                    .background(if (canSend) Color.White else AiPanelHigh)
                                    .clickable(enabled = canSend) { send() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.ArrowUpward,
                                    contentDescription = "Send",
                                    tint = if (canSend) AiBlack else AiMuted,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Text(
                            "$NewAiName can make mistakes.",
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            color = AiMuted.copy(alpha = 0.7f),
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                // Drawer scrim
                AnimatedVisibility(drawerOpen, enter = fadeIn(), exit = fadeOut()) {
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { drawerOpen = false },
                    )
                }
                AnimatedVisibility(
                    drawerOpen,
                    enter = slideInHorizontally { -it },
                    exit = slideOutHorizontally { -it },
                ) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.width(maxWidth * 0.82f).fillMaxHeight().background(AiBlack)
                                .padding(top = 12.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(NewAiName, color = AiText, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                RoundIconButton(Icons.Outlined.Search, "Search chats") { toast = "Search is coming soon" }
                            }
                            NewAiMenu.forEach { item ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { toast = "${item.label} is coming soon" }
                                        .padding(horizontal = 20.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(item.icon, contentDescription = null, tint = AiText, modifier = Modifier.size(24.dp))
                                    Spacer(Modifier.width(16.dp))
                                    Text(item.label, color = AiText, fontSize = 17.sp)
                                }
                            }
                            Text("Recents", color = AiMuted, fontSize = 14.sp, modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp))
                            LazyColumn(Modifier.weight(1f)) {
                                if (recents.isEmpty()) {
                                    item {
                                        Text(
                                            "Chats you start here will show up in this list.",
                                            color = AiMuted.copy(alpha = 0.8f),
                                            fontSize = 14.sp,
                                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                                items(recents) { title ->
                                    Text(
                                        title,
                                        color = AiText,
                                        fontSize = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth().clickable { drawerOpen = false }
                                            .padding(horizontal = 20.dp, vertical = 11.dp),
                                    )
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    Modifier.clip(RoundedCornerShape(50)).background(AiPanel)
                                        .clickable { newChat() }
                                        .padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = null, tint = AiText, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Chat", color = AiText, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                }
                                Spacer(Modifier.weight(1f))
                                Box(
                                    Modifier.size(44.dp).clip(CircleShape).background(AiGreen)
                                        .clickable { drawerOpen = false; onDismiss() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(initials, color = AiBlack, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    toast != null,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp),
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(AiPanelHigh).padding(horizontal = 18.dp, vertical = 10.dp)) {
                        Text(toast.orEmpty(), color = AiText, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundIconButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(AiPanel).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = AiText, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun UsageRing(value: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 4.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(AiPanelHigh, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(AiBlue, -90f, 360f * value.coerceIn(0, 100) / 100f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text("$value", color = AiText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun GaugeGlyph() {
    Canvas(Modifier.size(22.dp)) {
        val stroke = 2.5.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(AiMuted, 150f, 240f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        drawArc(AiBlue, 150f, 130f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

@Composable
private fun MessageBubble(m: NewAiMessage) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
        Box(
            Modifier.fillMaxWidth(0.82f),
            contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Surface(
                color = if (m.fromUser) AiPanelHigh else Color.Transparent,
                shape = RoundedCornerShape(20.dp),
                border = if (m.fromUser) null else BorderStroke(1.dp, AiPanel),
            ) {
                Text(m.text, color = AiText, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
    }
}
