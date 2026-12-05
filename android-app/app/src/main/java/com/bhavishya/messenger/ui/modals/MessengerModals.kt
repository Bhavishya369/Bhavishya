package com.bhavishya.messenger.ui.modals

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.bhavishya.messenger.core.StringNormalizer
import com.bhavishya.messenger.data.model.BetterUiConfig
import com.bhavishya.messenger.data.model.ChatMessage
import com.bhavishya.messenger.data.model.CrazyOnlineUserItem
import com.bhavishya.messenger.data.model.DeviceNotificationEntry
import com.bhavishya.messenger.data.model.OtherUserBetterUiPreset
import com.bhavishya.messenger.data.model.RegisteredUserEntry
import com.bhavishya.messenger.data.model.UserSettingsData
import com.bhavishya.messenger.ui.components.BetterUiSurfaceRole
import com.bhavishya.messenger.ui.components.UserAvatarView
import com.bhavishya.messenger.ui.components.betterUiGlass
import com.bhavishya.messenger.ui.theme.ChatBackgroundPresets
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import com.bhavishya.messenger.ui.theme.LocalMessengerColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessengerMenuBottomSheet(
    isAdmin: Boolean,
    settings: UserSettingsData,
    currentDeviceNotificationsEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfigureNotifications: () -> Unit,
    onToggleCurrentDeviceNotifications: (Boolean) -> Unit,
    onToggleBetterUi: (Boolean) -> Unit,
    onOpenBetterUiSettings: () -> Unit,
    onUploadProfilePicture: () -> Unit,
    onOpenChatBackground: () -> Unit,
    onOpenMediaGallery: () -> Unit,
    onOpenClearChat: () -> Unit,
    onClearSiteCache: () -> Unit,
    onOpenChangeUsername: () -> Unit,
    onSwitchToAdminPanel: () -> Unit,
    onOpenExportChat: () -> Unit,
    onOpenSwitchChannel: () -> Unit,
    onOpenAdminUsers: () -> Unit,
    onOpenSettings: () -> Unit,
    onLogout: () -> Unit
) {
    val colors = LocalMessengerColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.menuBg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 26.dp)
        ) {
            MenuSheetActionRow(Icons.Default.Notifications, "Configure Notifications") { onDismiss(); onConfigureNotifications() }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleCurrentDeviceNotifications(!currentDeviceNotificationsEnabled) }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
                    Text("Current Device Notifications", color = colors.textPrimary, fontFamily = LatoFontFamily, fontSize = 15.sp)
                }
                Switch(checked = currentDeviceNotificationsEnabled, onCheckedChange = onToggleCurrentDeviceNotifications)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleBetterUi(!settings.betterUiEnabled) }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                    Text("Better UI", color = colors.textPrimary, fontFamily = LatoFontFamily, fontSize = 15.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onDismiss(); onOpenBetterUiSettings() }) {
                        Icon(Icons.Default.Settings, contentDescription = "Configure Better UI", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                    }
                    Switch(checked = settings.betterUiEnabled, onCheckedChange = onToggleBetterUi)
                }
            }

            MenuSheetActionRow(Icons.Default.AccountCircle, "Profile Picture") { onDismiss(); onUploadProfilePicture() }
            MenuSheetActionRow(Icons.Default.Wallpaper, "Chat Background") { onDismiss(); onOpenChatBackground() }
            MenuSheetActionRow(Icons.Default.PermMedia, "Media") { onDismiss(); onOpenMediaGallery() }
            MenuSheetActionRow(Icons.Default.DeleteSweep, "Clear Chat") { onDismiss(); onOpenClearChat() }
            MenuSheetActionRow(Icons.Default.Cached, "Clear Site Cache") { onDismiss(); onClearSiteCache() }
            MenuSheetActionRow(Icons.Default.Edit, "Change Username") { onDismiss(); onOpenChangeUsername() }
            if (isAdmin) {
                MenuSheetActionRow(Icons.Default.AdminPanelSettings, "Admin Panel") { onDismiss(); onSwitchToAdminPanel() }
            }
            MenuSheetActionRow(Icons.Default.Download, "Export Chat") { onDismiss(); onOpenExportChat() }
            if (isAdmin) {
                MenuSheetActionRow(Icons.Default.SwapHoriz, "Switch Channel") { onDismiss(); onOpenSwitchChannel() }
                MenuSheetActionRow(Icons.Default.Group, "Users") { onDismiss(); onOpenAdminUsers() }
            }
            MenuSheetActionRow(Icons.Default.Settings, "Settings") { onDismiss(); onOpenSettings() }
            HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
            MenuSheetActionRow(Icons.AutoMirrored.Filled.Logout, "Logout", tint = colors.danger) {
                onDismiss(); onLogout()
            }
        }
    }
}

@Composable
private fun MenuSheetActionRow(
    icon: ImageVector,
    label: String,
    tint: Color? = null,
    onClick: () -> Unit
) {
    val colors = LocalMessengerColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint ?: colors.textPrimary, modifier = Modifier.size(20.dp))
        Text(label, color = tint ?: colors.textPrimary, fontFamily = LatoFontFamily, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ProfilePreviewDialog(
    username: String,
    profileImageUrl: String?,
    onDownloadPhoto: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    val hasPhoto = !profileImageUrl.isNullOrBlank()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 330.dp)
                .fillMaxWidth()
                .betterUiGlass(
                    shape = RoundedCornerShape(18.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UserAvatarView(username = username, profileUrl = profileImageUrl, size = 128.dp)
            Text(
                text = username,
                color = colors.textPrimary,
                fontFamily = LatoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp
            )
            Text(
                text = if (hasPhoto) "Profile image available" else "No profile image available",
                color = colors.textSecondary,
                fontFamily = LatoFontFamily,
                fontSize = 12.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                Button(
                    onClick = { onDownloadPhoto(profileImageUrl.orEmpty()) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Download", color = Color.White)
                }
                OutlinedButton(onClick = onDismiss) {
                    Text("Close", color = colors.textPrimary)
                }
            }
        }
    }
}

@Composable
fun ReactionPickerDialog(
    recentReactions: List<String>,
    onPickEmoji: (String) -> Unit,
    onOpenFullEmojiPicker: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    val basePresets = listOf(
        "👍", "❤️", "😂", "😮", "😢",
        "🙏", "🔥", "👏", "😍", "🎉",
        "🤔", "🥳", "😭", "🤯", "💯",
        "🙌", "✨", "😎", "🤩", "😡",
        "🫡", "🫶", "🤝", "👀", "💀"
    )
    val gridEmojis = remember(recentReactions) {
        (recentReactions + basePresets).distinct().take(25)
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 330.dp)
                .fillMaxWidth()
                .betterUiGlass(
                    shape = RoundedCornerShape(20.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("React", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, fontFamily = LatoFontFamily)
                TextButton(onClick = { onDismiss(); onOpenFullEmojiPicker() }) {
                    Text("More +", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            for (rowIdx in 0 until 5) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    for (colIdx in 0 until 5) {
                        val emoji = gridEmojis.getOrNull(rowIdx * 5 + colIdx)
                        if (emoji != null) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .clickable { onPickEmoji(emoji) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = emoji, fontSize = 24.sp)
                            }
                        } else {
                            Spacer(modifier = Modifier.size(44.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SeenByDialog(
    message: ChatMessage,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    val viewers = message.seenBy.values.sortedByDescending { it.seenAt }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 350.dp)
                .fillMaxWidth()
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModalHeader("Seen by (${viewers.size})", onDismiss)
            if (viewers.isEmpty()) {
                Text("No one has seen this message yet.", color = colors.textSecondary, fontSize = 13.sp)
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(viewers) { v ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                UserAvatarView(username = v.name, profileUrl = null, size = 30.dp)
                                Text(v.name, color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            val timeStr = if (v.seenAt > 0L) {
                                SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(v.seenAt))
                            } else ""
                            Text(timeStr, color = colors.textSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReactionUsersDialog(
    emoji: String,
    users: List<String>,
    currentUsername: String,
    onRemoveSelfReaction: () -> Unit,
    onDismiss: () -> Unit,
    profileImages: Map<String, String> = emptyMap()
) {
    val colors = LocalMessengerColors.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 350.dp)
                .fillMaxWidth()
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModalHeader("Reactions $emoji", onDismiss)
            LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(users) { entry ->
                    val displayName = entry.substringBefore(":")
                    val isSelf = StringNormalizer.normalizeName(displayName) == StringNormalizer.normalizeName(currentUsername)
                    val safeKey = StringNormalizer.getFirebaseSafeUserKey(displayName)
                    val pUrl = profileImages[safeKey]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            UserAvatarView(username = displayName, profileUrl = pUrl, size = 40.dp)
                            Text(
                                text = if (isSelf) "$displayName (You)" else displayName,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(text = emoji, fontSize = 18.sp)
                            if (isSelf) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(colors.danger, CircleShape)
                                        .clickable { onRemoveSelfReaction(); onDismiss() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove reaction", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EditMessageDialog(
    message: ChatMessage,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    var text by remember(message.key) { mutableStateOf(message.text) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 370.dp)
                .fillMaxWidth()
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ModalHeader("Edit Message", onDismiss)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = colors.textSecondary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    enabled = text.trim().isNotEmpty(),
                    onClick = { onSave(text.trim()); onDismiss() },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                ) {
                    Text("Save", color = Color.White)
                }
            }
        }
    }
}

@Composable
fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    isDanger: Boolean = true,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 340.dp)
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(message, color = colors.textSecondary, fontSize = 14.sp)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
                Button(
                    onClick = { onConfirm(); onDismiss() },
                    colors = ButtonDefaults.buttonColors(containerColor = if (isDanger) colors.danger else colors.accent)
                ) { Text(confirmLabel, color = Color.White) }
            }
        }
    }
}

@Composable
fun DeviceNotificationsDialog(
    devices: List<DeviceNotificationEntry>,
    currentDeviceId: String,
    onToggleDevice: (deviceKey: String, enabled: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModalHeader("Notification Devices", onDismiss)
            if (devices.isEmpty()) {
                Text("No registered devices found yet. Enable notifications on this device to register it.", color = colors.textSecondary, fontSize = 13.sp)
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(devices) { d ->
                        val isCurrent = d.deviceKey.contains(currentDeviceId, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.messageBg)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isCurrent) "${d.label} (This device)" else d.label,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = if (d.offline) "Offline" else "Active",
                                    color = colors.textSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(checked = d.enabled, onCheckedChange = { onToggleDevice(d.deviceKey, it) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatBackgroundDialog(
    selectedBackground: String,
    customBackgroundUrl: String,
    onSelectPreset: (String) -> Unit,
    onPickCustomImage: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ModalHeader("Chat Background", onDismiss)
            ChatBackgroundPresets.PRESET_IDS.forEach { preset ->
                val isSelected = selectedBackground == preset
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ChatBackgroundPresets.brushFor(preset, colors.isDark))
                        .border(if (isSelected) 2.dp else 1.dp, if (isSelected) colors.accent else colors.border, RoundedCornerShape(10.dp))
                        .clickable { onSelectPreset(preset); onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ChatBackgroundPresets.labelFor(preset),
                        color = if (preset == "default") colors.textPrimary else Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    if (isSelected) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White)
                }
            }
            if (customBackgroundUrl.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.messageBg)
                        .border(if (selectedBackground == "custom") 2.dp else 1.dp, colors.accent, RoundedCornerShape(10.dp))
                        .clickable { onSelectPreset("custom"); onDismiss() }
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Saved Custom Wallpaper", color = colors.textPrimary, fontWeight = FontWeight.Bold)
                    if (selectedBackground == "custom") Icon(Icons.Default.Check, contentDescription = null, tint = colors.accent)
                }
            }
            Button(
                onClick = { onDismiss(); onPickCustomImage() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Upload Custom Background (<= 5 MB)")
            }
        }
    }
}

@Composable
fun ConfirmClearChatDialog(
    channelName: String,
    allChannels: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 340.dp)
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (allChannels) "Clear ALL Channels?" else "Clear Chat?",
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
            Text(
                text = if (allChannels) {
                    "This will permanently delete ALL messages across EVERY channel for everyone. Continue?"
                } else {
                    "This will permanently delete messages in $channelName for everyone. Continue?"
                },
                color = colors.textSecondary,
                fontSize = 14.sp
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
                Button(
                    onClick = { onConfirm(); onDismiss() },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.danger)
                ) { Text("Clear", color = Color.White) }
            }
        }
    }
}

@Composable
fun ChangeUsernameDialog(
    currentUsername: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    var name by remember { mutableStateOf(currentUsername) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 350.dp)
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ModalHeader("Change Username", onDismiss)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("New Username") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = name.trim().isNotEmpty(),
                onClick = { onSave(name.trim()); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save Username") }
        }
    }
}

@Composable
fun ExportChatDialog(
    onExportLast100: () -> Unit,
    onExportAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 340.dp)
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModalHeader("Export Chat", onDismiss)
            Button(
                onClick = { onExportLast100(); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Last 100 Messages (.txt)") }
            OutlinedButton(
                onClick = { onExportAll(); onDismiss() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("All Messages (.txt)", color = colors.textPrimary) }
        }
    }
}

@Composable
fun SummonUserDialog(
    targetUsername: String,
    onSendSummon: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    var reason by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ModalHeader("Summon $targetUsername", onDismiss)
            OutlinedTextField(
                value = reason,
                onValueChange = { reason = it },
                placeholder = { Text("Reason (optional)...") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { onSendSummon(reason.trim()); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Send Notification") }
        }
    }
}

@Composable
fun AdminSwitchChannelDialog(
    currentChannel: String,
    discoveredChannels: List<String> = listOf("general", "admin"),
    onSwitchChannel: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    var code by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 350.dp)
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModalHeader("Switch Channel", onDismiss)
            Text("Current: $currentChannel", color = colors.textSecondary, fontSize = 12.sp)
            if (discoveredChannels.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    discoveredChannels.forEach { ch ->
                        ChipButton("#$ch", ch == currentChannel) {
                            onSwitchChannel(ch)
                            onDismiss()
                        }
                    }
                }
            }
            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                placeholder = { Text("general, admin, 100, or p-100") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = code.trim().isNotEmpty(),
                onClick = { onSwitchChannel(code.trim()); onDismiss() },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Switch") }
        }
    }
}

@Composable
fun AdminUsersDialog(
    users: List<RegisteredUserEntry>,
    onImpersonateUser: (RegisteredUserEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(users, query) {
        if (query.isBlank()) users else users.filter {
            it.username.contains(query, ignoreCase = true) || it.channel.contains(query, ignoreCase = true)
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 390.dp)
                .fillMaxWidth()
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModalHeader("Registered Users (${users.size})", onDismiss)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search users...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered) { u ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.messageBg)
                            .clickable { onImpersonateUser(u); onDismiss() }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        UserAvatarView(username = u.username, profileUrl = u.profileImage, size = 34.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(u.username, color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                text = "${if (u.isOnline) "Online" else "Offline"} • ch: ${u.channel}",
                                color = colors.textSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(if (u.isOnline) colors.success else colors.textSecondary.copy(alpha = 0.4f))
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AddSecurePasswordDialog(
    onSavePassword: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    var pw1 by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var showPw1 by remember { mutableStateOf(false) }
    var showPw2 by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModalHeader("Add Secure Password", onDismiss)
            OutlinedTextField(
                value = pw1,
                onValueChange = { pw1 = it; err = null },
                label = { Text("New Password") },
                visualTransformation = if (showPw1) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPw1 = !showPw1 }) {
                        Icon(if (showPw1) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = "Toggle password visibility")
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = pw2,
                onValueChange = { pw2 = it; err = null },
                label = { Text("Confirm Password") },
                visualTransformation = if (showPw2) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPw2 = !showPw2 }) {
                        Icon(if (showPw2) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = "Toggle password visibility")
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (err != null) Text(err!!, color = colors.danger, fontSize = 12.sp)
            Button(
                onClick = {
                    when {
                        pw1.length < 4 -> err = "Password must be at least 4 characters."
                        pw1 != pw2 -> err = "Passwords do not match."
                        else -> { onSavePassword(pw1); onDismiss() }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save Secure Password") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BetterUiSettingsDialog(
    initialConfig: BetterUiConfig,
    otherPresets: List<OtherUserBetterUiPreset>,
    onConfigChange: (BetterUiConfig) -> Unit,
    onFetchOtherPresets: () -> Unit,
    onRestoreDefaults: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalMessengerColors.current
    var cfg by remember(initialConfig) { mutableStateOf(initialConfig) }
    var showOtherPicker by remember { mutableStateOf(false) }
    var activeSliderId by remember { mutableStateOf<String?>(null) }

    fun update(next: BetterUiConfig) {
        cfg = next
        onConfigChange(next)
    }

    val magText = remember(cfg.magnification) {
        String.format(Locale.US, "%.2f×", 1f + (cfg.magnification.coerceIn(0, 100) / 200f))
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .betterUiGlass(
                    shape = RoundedCornerShape(18.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModalHeader("Better UI Settings", onDismiss)

            // Sticky Live Preview Window
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ChatBackgroundPresets.brushFor("gradient1", colors.isDark))
                    .padding(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .betterUiGlass(
                            enabled = true,
                            overrideConfig = cfg,
                            shape = RoundedCornerShape(14.dp),
                            role = BetterUiSurfaceRole.MESSAGE_SENT
                        )
                        .padding(12.dp)
                ) {
                    Text(
                        text = "Liquid Glass Preview — Transparency ${cfg.transparency}% • Blur ${cfg.blur}px • $magText",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BetterUiSlider("transparency", "Transparency", cfg.transparency, 0..100, "${cfg.transparency}%", activeSliderId, { activeSliderId = it }) {
                    update(cfg.copy(transparency = it))
                }
                BetterUiSlider("magnification", "Font Size", cfg.magnification, 0..100, magText, activeSliderId, { activeSliderId = it }) {
                    update(cfg.copy(magnification = it))
                }
                BetterUiSlider("blur", "Blur", cfg.blur, 0..60, "${cfg.blur}px", activeSliderId, { activeSliderId = it }) {
                    update(cfg.copy(blur = it))
                }
                BetterUiSlider("tintIntensity", "Tint Intensity", cfg.tintIntensity, 0..100, "${cfg.tintIntensity}%", activeSliderId, { activeSliderId = it }) {
                    update(cfg.copy(tintIntensity = it))
                }
                BetterUiSlider("shadowIntensity", "Inner Shadow Intensity", cfg.shadowIntensity, 0..100, "${cfg.shadowIntensity}%", activeSliderId, { activeSliderId = it }) {
                    update(cfg.copy(shadowIntensity = it))
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Glass Border", color = colors.textPrimary, fontSize = 13.sp)
                    Switch(checked = cfg.border, onCheckedChange = { update(cfg.copy(border = it)) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Dynamic Tint Color", color = colors.textPrimary, fontSize = 13.sp)
                    Switch(checked = cfg.dynamicTint, onCheckedChange = { update(cfg.copy(dynamicTint = it)) })
                }

                // Conditional Manual Tint Color swatches (only when dynamicTint == false)
                if (!cfg.dynamicTint) {
                    val curTint = cfg.normalizedTintColor()
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Tint Color", color = colors.textPrimary, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ColorCircleSwatch(Color.White, "White", curTint == "white", colors.accent) {
                                update(cfg.copy(tintColor = "white"))
                            }
                            ColorCircleSwatch(Color.Black, "Black", curTint == "black", colors.accent) {
                                update(cfg.copy(tintColor = "black"))
                            }
                        }
                    }
                }

                // Interface Tint Mode ("match" | "dark" | "light")
                var tintDropExpanded by remember { mutableStateOf(false) }
                val normMode = cfg.normalizedInterfaceTintMode()
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Interface Tint", color = colors.textPrimary, fontSize = 13.sp)
                    Box {
                        OutlinedButton(onClick = { tintDropExpanded = true }) {
                            val lbl = when (normMode) {
                                "dark" -> "Dark"
                                "light" -> "Light"
                                else -> "Match Better UI"
                            }
                            Text(lbl, color = colors.textPrimary, fontSize = 11.sp)
                        }
                        DropdownMenu(expanded = tintDropExpanded, onDismissRequest = { tintDropExpanded = false }) {
                            listOf("match" to "Match Better UI", "dark" to "Dark", "light" to "Light").forEach { (id, lbl) ->
                                DropdownMenuItem(
                                    text = { Text(lbl) },
                                    onClick = { update(cfg.copy(interfaceTintMode = id)); tintDropExpanded = false }
                                )
                            }
                        }
                    }
                }

                // Shadow Color circular swatches
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Shadow Color", color = colors.textPrimary, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ColorCircleSwatch(Color.White, "White", cfg.shadowColor == "white", colors.accent) {
                            update(cfg.copy(shadowColor = "white"))
                        }
                        ColorCircleSwatch(Color.Black, "Black", cfg.shadowColor == "black", colors.accent) {
                            update(cfg.copy(shadowColor = "black"))
                        }
                    }
                }

                // Exact 3x3 Inner Shadow Style swatch grid
                Text("Inner Shadow Style", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                val styles = listOf(
                    "none" to "None",
                    "soft" to "Soft",
                    "topLeft" to "Top Left",
                    "top" to "Top",
                    "topRight" to "Top Right",
                    "deep" to "Deep",
                    "left" to "Left",
                    "right" to "Right",
                    "bottomRight" to "Bottom Right"
                )
                val curStyle = cfg.normalizedShadowStyle()
                for (r in 0 until 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (c in 0 until 3) {
                            val (styleId, label) = styles[r * 3 + c]
                            val selected = curStyle == styleId
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .betterUiGlass(
                                        enabled = true,
                                        overrideConfig = cfg.copy(shadowStyle = styleId, shadowIntensity = 90),
                                        shape = RoundedCornerShape(10.dp),
                                        role = BetterUiSurfaceRole.SOFT
                                    )
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) colors.accent else colors.border,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { update(cfg.copy(shadowStyle = styleId)) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) colors.accent else colors.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        onFetchOtherPresets()
                        showOtherPicker = true
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Use Other's Settings", color = colors.accent, fontSize = 12.sp)
                }
                OutlinedButton(onClick = onRestoreDefaults) {
                    Text("Restore", color = colors.danger, fontSize = 12.sp)
                }
            }
        }
    }

    if (showOtherPicker) {
        var userSearch by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { showOtherPicker = false }) {
            Column(
                modifier = Modifier
                    .widthIn(max = 370.dp)
                    .fillMaxWidth()
                    .betterUiGlass(
                        shape = RoundedCornerShape(16.dp),
                        fallbackColor = colors.modalBg,
                        fallbackBorderColor = colors.border,
                        role = BetterUiSurfaceRole.INTERFACE
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ModalHeader("Other Users' Better UI") { showOtherPicker = false }
                OutlinedTextField(
                    value = userSearch,
                    onValueChange = { userSearch = it },
                    placeholder = { Text("Search users...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val matching = otherPresets.filter { it.username.contains(userSearch, ignoreCase = true) }
                if (matching.isEmpty()) {
                    Text("No saved Better UI presets found.", color = colors.textSecondary, fontSize = 13.sp)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(matching) { p ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.messageBg)
                                    .clickable {
                                        update(p.config.copy(enabled = true))
                                        showOtherPicker = false
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                UserAvatarView(username = p.username, profileUrl = p.profileImage, size = 32.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(p.username, color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text("Transparency ${p.config.transparency}% • Blur ${p.config.blur}px", color = colors.textSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorCircleSwatch(
    swatchColor: Color,
    contentDescription: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(swatchColor, CircleShape)
            .border(
                width = if (selected) 2.5.dp else 1.dp,
                color = if (selected) accentColor else Color.Gray.copy(alpha = 0.6f),
                shape = CircleShape
            )
            .clickable(onClick = onClick)
    )
}

@Composable
private fun BetterUiSlider(
    id: String,
    label: String,
    value: Int,
    range: IntRange,
    formattedValue: String,
    activeSliderId: String?,
    onActiveChanged: (String?) -> Unit,
    onChange: (Int) -> Unit
) {
    val colors = LocalMessengerColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val dragged by interactionSource.collectIsDraggedAsState()
    if (dragged && activeSliderId != id) {
        onActiveChanged(id)
    } else if (!dragged && activeSliderId == id) {
        onActiveChanged(null)
    }
    val rowAlpha = if (activeSliderId == null || activeSliderId == id) 1f else 0.45f

    Column(modifier = Modifier.alpha(rowAlpha)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = colors.textPrimary, fontSize = 13.sp)
            Text(formattedValue, color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            interactionSource = interactionSource,
            colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent)
        )
    }
}

@Composable
private fun ChipButton(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalMessengerColors.current
    Text(
        text = label,
        color = if (selected) Color.White else colors.textPrimary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.accent else colors.messageBg)
            .border(1.dp, if (selected) colors.accent else colors.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
fun FullSettingsDialog(
    username: String,
    isAdmin: Boolean,
    settings: UserSettingsData,
    currentDeviceEnabled: Boolean,
    crazyOnlineUsers: List<CrazyOnlineUserItem>,
    crazyActiveMap: Map<String, Boolean>,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleCurrentDeviceNotifications: (Boolean) -> Unit,
    onOpenDeviceNotifications: () -> Unit,
    onChangeLoadingTheme: (dynamic: Boolean, theme: String) -> Unit,
    onUploadProfilePicture: () -> Unit,
    onOpenChangeUsername: () -> Unit,
    onOpenAddPassword: () -> Unit,
    onOpenChatBackground: () -> Unit,
    onAdminCrazyAll: (Boolean) -> Unit,
    onAdminCrazyUser: (userKey: String, active: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onToggleTheme: (() -> Unit)? = null,
    onToggleBetterUi: ((Boolean) -> Unit)? = null,
    onOpenBetterUiSettings: (() -> Unit)? = null,
    onOpenMediaGallery: (() -> Unit)? = null,
    onOpenExportChat: (() -> Unit)? = null,
    onOpenClearChat: (() -> Unit)? = null,
    onOpenSwitchChannel: (() -> Unit)? = null,
    onOpenAdminUsers: (() -> Unit)? = null
) {
    val colors = LocalMessengerColors.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .betterUiGlass(
                    shape = RoundedCornerShape(18.dp),
                    fallbackColor = colors.modalBg,
                    fallbackBorderColor = colors.border,
                    role = BetterUiSurfaceRole.INTERFACE
                )
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModalHeader("Settings", onDismiss)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Appearance
                SettingsSectionCard("Appearance") {
                    if (onToggleTheme != null) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Dark Theme", color = colors.textPrimary, fontSize = 14.sp)
                            Switch(checked = colors.isDark, onCheckedChange = { onToggleTheme() })
                        }
                    }
                    if (onToggleBetterUi != null) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Better UI (Liquid Glass)", color = colors.textPrimary, fontSize = 14.sp)
                            Switch(checked = settings.betterUiEnabled, onCheckedChange = onToggleBetterUi)
                        }
                    }
                    if (onOpenBetterUiSettings != null) {
                        OutlinedButton(onClick = { onDismiss(); onOpenBetterUiSettings() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Customize Better UI", color = colors.accent)
                        }
                    }
                    OutlinedButton(onClick = { onDismiss(); onOpenChatBackground() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Change Chat Background", color = colors.textPrimary)
                    }
                }

                // 2. Notifications
                SettingsSectionCard("Notifications") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Notifications", color = colors.textPrimary, fontSize = 14.sp)
                            Text(
                                "Receive notifications for new messages in general chat",
                                color = colors.textSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Switch(checked = settings.notificationsEnabled, onCheckedChange = onToggleNotifications)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("This Device Notifications", color = colors.textPrimary, fontSize = 14.sp)
                        Switch(checked = currentDeviceEnabled, onCheckedChange = onToggleCurrentDeviceNotifications)
                    }
                    OutlinedButton(onClick = { onDismiss(); onOpenDeviceNotifications() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Manage Notification Devices", color = colors.accent)
                    }
                }

                // 3. Loading Screen
                SettingsSectionCard("Loading Screen") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Follow Messenger Theme", color = colors.textPrimary, fontSize = 14.sp)
                        Switch(
                            checked = settings.loadingThemeDynamic,
                            onCheckedChange = { onChangeLoadingTheme(it, settings.loadingTheme) }
                        )
                    }
                    if (!settings.loadingThemeDynamic) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Dark Loading Screen", color = colors.textPrimary, fontSize = 14.sp)
                            Switch(
                                checked = settings.loadingTheme == "dark",
                                onCheckedChange = { onChangeLoadingTheme(false, if (it) "dark" else "light") }
                            )
                        }
                    }
                }

                // 4. Profile & Account
                SettingsSectionCard("Profile") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            UserAvatarView(username = username, profileUrl = settings.profileImage, size = 40.dp)
                            Column {
                                Text(username, color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(if (isAdmin) "Admin" else "Member", color = colors.textSecondary, fontSize = 11.sp)
                            }
                        }
                        OutlinedButton(onClick = onUploadProfilePicture) {
                            Text("Upload Photo", color = colors.accent, fontSize = 12.sp)
                        }
                    }
                    OutlinedButton(onClick = { onDismiss(); onOpenChangeUsername() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Change Username", color = colors.textPrimary, fontSize = 12.sp)
                    }
                }

                // 5. Chat & Media
                if (onOpenMediaGallery != null || onOpenExportChat != null || onOpenClearChat != null) {
                    SettingsSectionCard("Chat & Media") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (onOpenMediaGallery != null) {
                                OutlinedButton(onClick = { onDismiss(); onOpenMediaGallery() }, modifier = Modifier.weight(1f)) {
                                    Text("Media", color = colors.textPrimary, fontSize = 12.sp)
                                }
                            }
                            if (onOpenExportChat != null) {
                                OutlinedButton(onClick = { onDismiss(); onOpenExportChat() }, modifier = Modifier.weight(1f)) {
                                    Text("Export", color = colors.textPrimary, fontSize = 12.sp)
                                }
                            }
                            if (onOpenClearChat != null) {
                                OutlinedButton(onClick = { onDismiss(); onOpenClearChat() }, modifier = Modifier.weight(1f)) {
                                    Text("Clear", color = colors.danger, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // 6. Security (Hidden for Admin per login.js)
                if (!isAdmin) {
                    SettingsSectionCard("Security") {
                        Text("Protect your account with an additional password", color = colors.textSecondary, fontSize = 12.sp)
                        Button(
                            onClick = { onDismiss(); onOpenAddPassword() },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Add Secure Password", fontSize = 12.sp)
                        }
                    }
                }

                // 7. Admin-Only Crazy & Channel Controls
                if (isAdmin) {
                    SettingsSectionCard("Admin Controls") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (onOpenSwitchChannel != null) {
                                OutlinedButton(onClick = { onDismiss(); onOpenSwitchChannel() }, modifier = Modifier.weight(1f)) {
                                    Text("Switch Channel", color = colors.textPrimary, fontSize = 12.sp)
                                }
                            }
                            if (onOpenAdminUsers != null) {
                                OutlinedButton(onClick = { onDismiss(); onOpenAdminUsers() }, modifier = Modifier.weight(1f)) {
                                    Text("Manage Users", color = colors.textPrimary, fontSize = 12.sp)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { onAdminCrazyAll(true) },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                                modifier = Modifier.weight(1f)
                            ) { Text("Trigger All", fontSize = 12.sp) }
                            OutlinedButton(
                                onClick = { onAdminCrazyAll(false) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Stop All", color = colors.danger, fontSize = 12.sp) }
                        }
                        if (crazyOnlineUsers.isEmpty()) {
                            Text("No users currently online.", color = colors.textSecondary, fontSize = 12.sp)
                        } else {
                            crazyOnlineUsers.forEach { u ->
                                val active = crazyActiveMap[u.userKey] == true
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(u.username, color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text("${u.deviceCount} active", color = colors.textSecondary, fontSize = 11.sp)
                                    }
                                    Button(
                                        onClick = { onAdminCrazyUser(u.userKey, !active) },
                                        colors = ButtonDefaults.buttonColors(containerColor = if (active) colors.danger else colors.accent)
                                    ) {
                                        Text(if (active) "Stop" else "Trigger", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val colors = LocalMessengerColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.messageBg)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, fontFamily = LatoFontFamily)
        content()
    }
}

@Composable
private fun ModalHeader(title: String, onDismiss: () -> Unit) {
    val colors = LocalMessengerColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = colors.textPrimary, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.textSecondary)
        }
    }
}
