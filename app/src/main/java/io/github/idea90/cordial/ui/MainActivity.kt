package io.github.idea90.cordial.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.core.content.ContextCompat
import io.github.idea90.cordial.CordialApp
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.notify.LiveService
import io.github.idea90.cordial.notify.Notifier

class MainActivity : ComponentActivity() {
    private val client: DiscordClient get() = (application as CordialApp).client

    /** A channel to open, from a tapped notification. */
    private var pendingChannel by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingChannel = intent?.getStringExtra(Notifier.EXTRA_CHANNEL)
        setContent {
            val c = client
            CordialTheme(c.prefs) {
                val context = LocalContext.current
                LaunchedEffect(c.notice) {
                    c.notice?.let {
                        Toast.makeText(context, it, Toast.LENGTH_LONG).show()
                        c.notice = null
                    }
                }
                LaunchedEffect(c.token, c.prefs.notifications) { LiveService.update(context) }
                when {
                    c.token == null -> LoginScreen(userAgent = c.userAgent, onToken = { c.signIn(it) })
                    c.addingAccount -> LoginScreen(
                        userAgent = c.userAgent,
                        onToken = { c.signIn(it) },
                        onCancel = { c.addingAccount = false },
                    )
                    else -> Home(c, pendingChannel, onOpened = { pendingChannel = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(Notifier.EXTRA_CHANNEL)?.let { pendingChannel = it }
    }

    override fun onStart() {
        super.onStart()
        client.visible = true
    }

    override fun onStop() {
        client.visible = false
        super.onStop()
    }
}

@Composable
private fun Home(c: DiscordClient, pendingChannel: String?, onOpened: () -> Unit) {
    val context = LocalContext.current
    val external = LocalUriHandler.current
    val stack = rememberSaveable(
        saver = listSaver<SnapshotStateList<String>, String>(save = { it.toList() }, restore = { it.toMutableStateList() })
    ) { mutableListOf<String>().toMutableStateList() }
    val nav = remember(c) { Nav(c, stack, external) }

    // Ask once for permission to show notifications (Android 13 and newer).
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && c.prefs.notifications &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(pendingChannel, c.ready) {
        val id = pendingChannel ?: return@LaunchedEffect
        if (!c.ready) return@LaunchedEffect
        nav.home()
        nav.openChannel(id)
        onOpened()
    }

    CompositionLocalProvider(LocalNav provides nav, LocalUriHandler provides nav.uriHandler) {
        val route = nav.top
        if (route != null) BackHandler { nav.back() }
        val arg = route?.substringAfter('/', "").orEmpty()
        when {
            route == null -> BrowseScreen(c)
            route.startsWith("chat/") -> ChatScreen(c, arg, onBack = { nav.back() })
            route == "mentions" -> MentionsScreen(c)
            route.startsWith("search/") -> SearchScreen(c, arg)
            route.startsWith("members/") -> MembersScreen(c, arg)
            route.startsWith("pins/") -> PinsScreen(c, arg)
            route.startsWith("forum/") -> ForumScreen(c, arg)
            route.startsWith("threads/") -> ThreadsScreen(c, arg)
            route == "friends" -> FriendsScreen(c)
            route == "settings" -> SettingsScreen(c)
            else -> BrowseScreen(c)
        }
        nav.profile?.let { (uid, gid) -> ProfileSheet(c, uid, gid) { nav.profile = null } }
        nav.serverInfo?.let { gid -> ServerInfoSheet(c, gid) { nav.serverInfo = null } }
    }
}
