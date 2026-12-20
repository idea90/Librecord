package io.github.idea90.cordial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.idea90.cordial.data.Cdn
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.data.User

@Composable
fun Avatar(user: User, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    AsyncImage(
        model = Cdn.avatar(user, if (size > 48.dp) 128 else 64),
        contentDescription = user.displayName,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(LocalLook.current.avatarShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

/** An image, or the first letters of [name] when there is no image. */
@Composable
fun IconOrInitials(url: String?, name: String, size: Dp, shape: Shape, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            AsyncImage(model = url, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            Text(
                initials(name),
                fontWeight = FontWeight.SemiBold,
                fontSize = if (size >= 44.dp) 15.sp else 12.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

fun initials(name: String): String =
    name.split(' ', '-', '_').filter { it.isNotBlank() }.take(3).joinToString("") { it.take(1) }.ifBlank { "?" }

/** Marks every chat read and says how many were caught up. */
internal fun markEverythingRead(c: DiscordClient) {
    val n = c.markEverythingRead()
    c.notice = when (n) {
        0 -> "Nothing unread."
        1 -> "Marked 1 chat as read."
        else -> "Marked $n chats as read."
    }
}

/** A small round dot that marks unread things. */
@Composable
fun Dot(modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface))
}

val Online = androidx.compose.ui.graphics.Color(0xFF23A55A)
val Idle = androidx.compose.ui.graphics.Color(0xFFF0B232)
val Dnd = androidx.compose.ui.graphics.Color(0xFFF23F43)
val OfflineGray = androidx.compose.ui.graphics.Color(0xFF80848E)

fun statusColor(status: String?) = when (status) {
    "online" -> Online
    "idle" -> Idle
    "dnd" -> Dnd
    else -> OfflineGray
}

fun statusLabel(status: String?) = when (status) {
    "online" -> "Online"
    "idle" -> "Idle"
    "dnd" -> "Do not disturb"
    "invisible" -> "Invisible"
    else -> "Offline"
}

/** An avatar with a small status dot in its corner. */
@Composable
fun AvatarWithStatus(user: User, status: String?, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    Box(modifier) {
        Avatar(user, size)
        if (status != null) {
            val dot = (size.value * 0.32f).coerceAtLeast(10f).dp
            Box(
                Modifier.align(Alignment.BottomEnd).size(dot).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface).padding((dot.value * 0.16f).coerceAtLeast(2f).dp).clip(CircleShape)
                    .background(statusColor(status))
            )
        }
    }
}

/** A red pill with a count, for mentions. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    // At least a circle, so single digits don't look squeezed.
    Box(
        modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(Dnd)
            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (count > 99) "99+" else count.toString(),
            color = androidx.compose.ui.graphics.Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 14.sp,
            maxLines = 1,
        )
    }
}

/** A title bar with a back button, used by the smaller screens. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BackBar(title: String, subtitle: String? = null, onBack: () -> Unit, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    androidx.compose.foundation.layout.Column {
        if (LocalCompactLandscape.current) {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                    .statusBarsPadding().height(44.dp).padding(start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                    )
                }
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                    Text(title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (subtitle != null) Text(subtitle, maxLines = 1, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                actions()
            }
        } else {
            androidx.compose.material3.TopAppBar(
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = onBack) {
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                title = {
                    androidx.compose.foundation.layout.Column {
                        Text(title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (subtitle != null) Text(subtitle, maxLines = 1, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = actions,
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        }
    }
}

/** A centered note for empty or loading screens. */
@Composable
fun CenterNote(text: String, loading: Boolean = false) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        if (loading) androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
        else Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
