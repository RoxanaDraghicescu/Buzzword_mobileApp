@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.buzzword.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.buzzword.CaptureActivity
import com.example.buzzword.ChatViewModel
import com.example.buzzword.Phone

@Composable
fun SettingsScreen(
    chatViewModel: ChatViewModel,
    accountEmail: String,
    onSignOut: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    val me by chatViewModel.me.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var askSignOut by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AccountCard(email = accountEmail, onSignOutClick = { askSignOut = true })
        ThisPhoneCard(me = me, all = chatViewModel.allPhones, onSelect = chatViewModel::setMe)
        SettingsRow(
            icon = Icons.Outlined.Info,
            title = "Diagnostics",
            subtitle = "Live sensor graphs",
            onClick = onOpenDiagnostics,
        )
        SettingsRow(
            icon = Icons.Outlined.Phone,
            title = "Capture tool",
            subtitle = "Test buzzing, feeling and hearing; flip, lift, face down",
            onClick = { context.startActivity(Intent(context, CaptureActivity::class.java)) },
        )
        SettingsRow(
            icon = Icons.Outlined.Build,
            title = "Error correction",
            subtitle = "Off, Repetition ×3, Hamming · coming in week 5",
            onClick = null,
        )
    }

    if (askSignOut) {
        AlertDialog(
            onDismissRequest = { askSignOut = false },
            title = { Text("Sign out?") },
            text = { Text("Your saved messages and history stay on this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    askSignOut = false
                    onSignOut()
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { askSignOut = false }) { Text("Cancel") } },
        )
    }
}

/** Who is signed in, with a Sign out button. */
@Composable
private fun AccountCard(email: String, onSignOutClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLowest),
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.Outlined.Person)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Signed in as", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(email, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(onClick = onSignOutClick, shape = MaterialTheme.shapes.medium) { Text("Sign out") }
        }
    }
}

/** Which phone this is. Two phones on the same table must have different names. */
@Composable
private fun ThisPhoneCard(me: Phone, all: List<Phone>, onSelect: (Phone) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLowest),
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.Outlined.Phone)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text("This phone", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Each phone on the table needs a different name.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                all.forEach { phone ->
                    FilterChip(
                        selected = phone.id == me.id,
                        onClick = { onSelect(phone) },
                        label = { Text(phone.name) },
                    )
                }
            }
        }
    }
}

/** One row: round icon, title, subtitle, and an arrow if it opens something. */
@Composable
private fun SettingsRow(icon: ImageVector, title: String, subtitle: String, onClick: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLowest),
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(enabled = onClick != null) { onClick?.invoke() },
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(icon)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (onClick != null) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RoundIcon(icon: ImageVector) {
    Box(
        Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
    }
}