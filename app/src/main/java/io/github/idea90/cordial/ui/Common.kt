package io.github.idea90.cordial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import io.github.idea90.cordial.data.User

@Composable
fun Avatar(user: User, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    AsyncImage(
        model = Cdn.avatar(user, if (size > 48.dp) 128 else 64),
        contentDescription = user.displayName,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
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

/** A small round dot that marks unread things. */
@Composable
fun Dot(modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface))
}
