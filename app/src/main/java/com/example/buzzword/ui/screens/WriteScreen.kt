@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.buzzword.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.buzzword.ChatViewModel
import com.example.buzzword.SavedMessagesViewModel
import com.example.buzzword.data.SavedMessage
import com.example.buzzword.table.TableManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** Write screen: type or pick a message, choose who it's for, send it. */
@Composable
fun WriteScreen(
    chatViewModel: ChatViewModel,
    savedViewModel: SavedMessagesViewModel = viewModel(factory = SavedMessagesViewModel.Factory),
) {
    val phones by chatViewModel.phones.collectAsStateWithLifecycle()
    val saved by savedViewModel.savedMessages.collectAsStateWithLifecycle()
    val sendState by chatViewModel.sendState.collectAsStateWithLifecycle()

    var text by rememberSaveable { mutableStateOf("") }
    var recipientId by rememberSaveable { mutableStateOf<Int?>(null) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val recipient = phones.find { it.id == recipientId }
    val sending = sendState.inProgress
    val canSend = text.isNotBlank() && recipient != null && !sending
    val max = SavedMessagesViewModel.MAX_TEXT_LENGTH

    // Flip to send: tell ChatViewModel what is ready, and forget it when this screen closes.
    LaunchedEffect(text, recipient) { chatViewModel.armFlipToSend(text, recipient) }
    DisposableEffect(Unit) { onDispose { chatViewModel.disarmFlipToSend() } }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionLabel("Message")
        OutlinedTextField(
            value = text,
            onValueChange = { if (it.length <= max) text = it },
            enabled = !sending,
            placeholder = { Text("Type up to $max characters") },
            textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
            minLines = 2,
            shape = MaterialTheme.shapes.medium,
            supportingText = {
                Text(
                    "${text.length} / $max",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.End,
                    color = if (text.length == max) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        val unsupported = ChatViewModel.unsupportedCharacters(text)
        if (unsupported.isNotEmpty()) {
            Text(
                "Can't be sent by vibration, will arrive as '?': ${unsupported.joinToString(" ")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        OutlinedButton(
            onClick = { showPicker = true },
            enabled = saved.isNotEmpty() && !sending,
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(Icons.Outlined.Star, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (saved.isEmpty()) "No saved messages yet" else "Pick a saved message")
        }

        Spacer(Modifier.height(8.dp))
        SectionLabel("Send to")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(phones, key = { it.id }) { phone ->
                val selected = phone.id == recipientId
                FilterChip(
                    selected = selected,
                    onClick = { recipientId = phone.id },
                    enabled = !sending,
                    label = { Text(phone.name) },
                    leadingIcon = if (selected) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else null,
                )
            }
        }

        Text(
            "Demo phones until the table can list real ones (week 6).",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Person 1's Encoder sends capitals only, so show what the other phone will read.
        if (text.isNotBlank()) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        "Arrives as",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "\"${ChatViewModel.textAsSent(text)}\"",
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "Buzzes for about ${"%.1f".format(Locale.US, ChatViewModel.sendMillis(text) / 1000.0)} s",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (canSend) FlipHintCard()

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { recipient?.let { chatViewModel.send(text, it) } },
            enabled = canSend,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Send now")
        }

        SendStatusCard(sendState)
    }

    if (showPicker) {
        PickSavedMessageSheet(
            saved = saved,
            onPick = { text = it.text.take(max) },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp),
    )
}

/** "Flip phone face-down" (activity diagram): shown when the message is ready. */
@Composable
private fun FlipHintCard() {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Refresh, contentDescription = null)
            Spacer(Modifier.width(16.dp))
            Column {
                Text("Ready: flip to send", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Turn the phone over and lay it face-down on the table.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** Waiting for a quiet table / Buzzing (with progress) / Waiting for the reply / Delivered / Not delivered. */
@Composable
private fun SendStatusCard(state: TableManager.SendState) {
    val colors = MaterialTheme.colorScheme
    val attemptNote: (Int) -> String = { attempt ->
        if (attempt == 1) "" else " · attempt $attempt of ${TableManager.MAX_ATTEMPTS}"
    }
    when (state) {
        TableManager.SendState.Idle -> Unit
        is TableManager.SendState.WaitingForQuiet -> StatusCard(
            container = colors.secondaryContainer,
            content = colors.onSecondaryContainer,
            title = "Waiting for a quiet table…",
            subtitle = "So two messages don't buzz at the same time${attemptNote(state.attempt)}",
            showProgressBar = true, // no progress given: the bar moves back and forth (unknown length)
        )
        is TableManager.SendState.Buzzing -> {
            // How far the buzzing is, updated 10 times a second from the start time and the length.
            var fraction by remember(state) { mutableFloatStateOf(0f) }
            LaunchedEffect(state) {
                while (fraction < 1f) {
                    val elapsed = System.currentTimeMillis() - state.startedAtMillis
                    fraction = if (state.durationMillis <= 0) 1f
                    else (elapsed.toFloat() / state.durationMillis).coerceIn(0f, 1f)
                    delay(100)
                }
            }
            val secondsLeft = ((1f - fraction) * state.durationMillis / 1000f).toInt()
            StatusCard(
                container = colors.secondaryContainer,
                content = colors.onSecondaryContainer,
                title = "Buzzing to ${state.to.name}… ${(fraction * 100).toInt()}%",
                subtitle = "About $secondsLeft s left${attemptNote(state.attempt)}",
                showProgressBar = true,
                progress = { fraction },
            )
        }
        is TableManager.SendState.WaitingForAck -> StatusCard(
            container = colors.secondaryContainer,
            content = colors.onSecondaryContainer,
            title = "Waiting for ${state.to.name} to buzz back…",
            subtitle = "If no answer comes, the message is sent again${attemptNote(state.attempt)}",
            showProgressBar = true,
        )
        is TableManager.SendState.Delivered -> StatusCard(
            container = colors.primaryContainer,
            content = colors.onPrimaryContainer,
            title = "Delivered to ${state.to.name}",
            subtitle = "Their phone buzzed back to confirm.",
            icon = Icons.Filled.CheckCircle,
        )
        is TableManager.SendState.NotDelivered -> StatusCard(
            container = colors.errorContainer,
            content = colors.onErrorContainer,
            title = "Not delivered",
            subtitle = "${state.to.name} didn't confirm after ${TableManager.MAX_ATTEMPTS} tries.",
            icon = Icons.Outlined.Warning,
        )
    }
}

/**
 * One status card. While sending it has a progress bar:
 * without [progress] the bar just moves (we don't know how long it takes), with it the bar is filled to that fraction.
 */
@Composable
private fun StatusCard(
    container: Color,
    content: Color,
    title: String,
    subtitle: String,
    icon: ImageVector? = null,
    showProgressBar: Boolean = false,
    progress: (() -> Float)? = null,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, contentDescription = null)
                    Spacer(Modifier.width(16.dp))
                }
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (showProgressBar) {
                Spacer(Modifier.height(12.dp))
                val barModifier = Modifier.fillMaxWidth().height(6.dp)
                if (progress == null) {
                    LinearProgressIndicator(modifier = barModifier, color = content, trackColor = content.copy(alpha = 0.2f))
                } else {
                    LinearProgressIndicator(progress = progress, modifier = barModifier, color = content, trackColor = content.copy(alpha = 0.2f))
                }
            }
        }
    }
}

/** Bottom sheet with the saved messages; tapping one fills in the text. */
@Composable
private fun PickSavedMessageSheet(
    saved: List<SavedMessage>,
    onPick: (SavedMessage) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text(
            "Pick a saved message",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(saved, key = { it.id }) { message ->
                ListItem(
                    headlineContent = { Text(message.title, fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text(message.text, fontFamily = FontFamily.Monospace) },
                    leadingContent = {
                        InitialAvatar(
                            message.title,
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer,
                            size = 40.dp,
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable {
                        onPick(message)
                        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
                    },
                )
            }
        }
    }
}