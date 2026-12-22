package io.github.idea90.cordial.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.lifecycle.Lifecycle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import io.github.idea90.cordial.CrashLog
import io.github.idea90.cordial.data.DiscordClient
import io.github.idea90.cordial.notify.LiveService
import io.github.idea90.cordial.notify.Notifier

class MainActivity : ComponentActivity() {
    private val app: CordialApp get() = application as CordialApp
    private val client: DiscordClient get() = app.client
    /** True once the client is built. It's built off the main thread at start-up; until then the window's background shows. */
    private var loaded by mutableStateOf(false)

    /** A channel to open, from a tapped notification. */
    private var pendingChannel by mutableStateOf<String?>(null)
    /** Covered by the lock screen until you unlock. */
    private var locked by mutableStateOf(false)
    private var leftAt = 0L

    private fun target(intent: Intent?): String? {
        val ch = intent?.getStringExtra(Notifier.EXTRA_CHANNEL) ?: return null
        val msg = intent.getStringExtra(io.github.idea90.cordial.notify.Reminders.EXTRA_MESSAGE)
        return if (msg != null) "$ch/$msg" else ch
    }

    /** A Discord link opened from another app (an invite, or a message or channel link). */
    private fun takeLink(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.dataString?.let { LinkInbox.pending = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingChannel = target(intent)
        if (savedInstanceState == null) { ShareInbox.take(intent); takeLink(intent) }
        CrashLog.watchFrames(this)
        setContent {
            var crash by remember { mutableStateOf(CrashLog.read(this@MainActivity)) }
            val report = crash
            if (report != null) {
                CordialTheme {
                    CrashScreen(report, onContinue = { CrashLog.clear(this@MainActivity); crash = null })
                }
            } else if (loaded) {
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
                    locked && c.prefs.hasLock -> LockScreen(c.prefs) { locked = false }
                    c.token == null -> LoginScreen(userAgent = c.userAgent, onToken = { c.signIn(it) })
                    c.addingAccount -> LoginScreen(
                        userAgent = c.userAgent,
                        onToken = { c.signIn(it) },
                        onCancel = { c.addingAccount = false },
                    )
                    else -> Box(Modifier.fillMaxSize()) {
                        Home(c, pendingChannel, onOpened = { pendingChannel = null })
                    }
                }
            }
            }
        }
        loadClient()
    }

    /** Waits for the client on a background thread, then shows the app. */
    private fun loadClient() {
        if (app.clientBuilt) { clientLoaded(); return }
        Thread({
            app.client
            runOnUiThread { if (!isDestroyed) clientLoaded() }
        }, "client-wait").start()
    }

    private fun clientLoaded() {
        if (loaded) return
        // The lock goes up before anything is shown, so nothing flashes behind it.
        locked = client.prefs.hasLock
        loaded = true
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) whenStarted()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        target(intent)?.let { pendingChannel = it }
        ShareInbox.take(intent)
        takeLink(intent)
    }

    override fun onStart() {
        super.onStart()
        CrashLog.mark("app shown")
        if (loaded) whenStarted()
    }

    private fun whenStarted() {
        val p = client.prefs
        if (p.hasLock && leftAt > 0 && System.currentTimeMillis() - leftAt >= p.lockDelay * 1000L) locked = true
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!p.hasLock)
        client.visible = true
    }

    override fun onStop() {
        leftAt = System.currentTimeMillis()
        CrashLog.mark("app hidden")
        if (loaded) client.visible = false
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
    // Export a chat: pick where the file goes, then fetch and write it.
    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val id = Exporter.pending
        Exporter.pending = null
        if (uri != null && id != null) Exporter.start(context, c, id, uri)
    }
    LaunchedEffect(Exporter.pending) {
        val id = Exporter.pending ?: return@LaunchedEffect
        runCatching { exportTo.launch(Exporter.fileName(c, id)) }.onFailure { Exporter.pending = null }
    }
    // Your top chats as app shortcuts.
    // Read through derivedStateOf, so new messages don't redraw the whole app unless the top 4 change.
    val topDms by remember(c) { derivedStateOf { if (c.ready) c.sortedDms().take(4).map { it.id + it.title } else emptyList() } }
    LaunchedEffect(topDms) { if (topDms.isNotEmpty()) io.github.idea90.cordial.notify.Shortcuts.update(context, c) }
    LaunchedEffect(pendingChannel, c.ready) {
        val id = pendingChannel ?: return@LaunchedEffect
        if (!c.ready) return@LaunchedEffect
        nav.home()
        val msg = id.substringAfter('/', "")
        if (msg.isNotEmpty()) nav.openMessage(id.substringBefore('/'), msg) else nav.openChannel(id)
        onOpened()
    }

    LaunchedEffect(LinkInbox.pending, c.ready) {
        val link = LinkInbox.pending ?: return@LaunchedEffect
        if (!c.ready) return@LaunchedEffect
        LinkInbox.pending = null
        nav.openUrl(link, fromOutside = true)
    }

    // Script plugins: start the turned-on ones, and let them open chats and their pages.
    val pluginState = c.prefs.plugins.enabled to c.prefs.plugins.all
    LaunchedEffect(pluginState) { io.github.idea90.cordial.plugins.Scripts.sync(c) }
    androidx.compose.runtime.SideEffect {
        io.github.idea90.cordial.plugins.Scripts.openChannel = { id -> nav.openChannel(id) }
        io.github.idea90.cordial.plugins.Scripts.openPage = { key -> nav.push("plugin/$key") }
    }

    CompositionLocalProvider(LocalNav provides nav, LocalUriHandler provides nav.uriHandler) {
        val route = nav.top
        if (route != null) BackHandler { nav.back() }
        val arg = route?.substringAfter('/', "").orEmpty()
        val activeGuildId = when {
            route == null -> null
            route.startsWith("server/") || route.startsWith("browse/") || route.startsWith("manage/") || route.startsWith("bans/") || route.startsWith("audit/") ||
                route.startsWith("automod/") || route.startsWith("webhooks/") -> arg
            route.startsWith("role/") || route.startsWith("amrule/") -> arg.substringBefore('/')
            route.startsWith("editch/") -> c.channel(arg)?.guildId
            route.startsWith("chat/") || route.startsWith("forum/") || route.startsWith("threads/") ||
                route.startsWith("pins/") || route.startsWith("members/") || route.startsWith("media/") -> c.channel(arg)?.guildId
            else -> null
        }
        val serverAccent = rememberGuildAccent(activeGuildId?.let { c.guild(it) }, c.prefs.serverPalette)
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // Turned sideways or on a big screen: lists on the left, the open screen on the right.
        val total = maxWidth
        val wide = total >= 720.dp
        val compactLandscape = wide && total > maxHeight && maxHeight < 520.dp
        androidx.compose.runtime.SideEffect { nav.replaceChats = wide }
        CompositionLocalProvider(LocalCompactLandscape provides compactLandscape) {
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width((total * 0.36f).coerceIn(300.dp, 420.dp)).fillMaxHeight()) { BrowseScreen(c) }
                androidx.compose.material3.VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    CordialTheme(c.prefs, accentOverride = serverAccent) {
                        ScreenTransition(route, stack.size) { r -> RouteContent(c, r, r?.substringAfter('/', "").orEmpty(), nav, pickChat = true) }
                    }
                }
            }
        } else CordialTheme(c.prefs, accentOverride = serverAccent) {
            ScreenTransition(route, stack.size) { r -> RouteContent(c, r, r?.substringAfter('/', "").orEmpty(), nav, pickChat = false) }
        }
        }
        }
        CordialTheme(c.prefs) {
            Box(Modifier.fillMaxSize()) {
                val incoming = c.calls.incoming
                val inVoice = c.voice.status != null
                val callOpen = c.voice.screenOpen && inVoice
                AnimatedVisibility(inVoice && !callOpen && incoming == null, Modifier.align(Alignment.BottomCenter), enter = barEnter, exit = barExit) {
                    VoiceBar(c)
                }
                AnimatedVisibility(callOpen, enter = coverEnter, exit = coverExit) {
                    CallScreen(
                        c,
                        onChat = { id -> c.voice.screenOpen = false; if (nav.top != "chat/$id") nav.openChannel(id) },
                        onProfile = { user, guild -> nav.openProfile(user, guild) },
                    )
                }
                val shown = rememberLast(incoming)
                AnimatedVisibility(incoming != null, Modifier.align(Alignment.BottomCenter), enter = barEnter, exit = barExit) {
                    if (shown != null) IncomingCallBar(c, shown)
                }
            }
        }
        nav.profile?.let { (uid, gid) -> ProfileSheet(c, uid, gid) { nav.profile = null } }
        nav.serverInfo?.let { gid -> ServerInfoSheet(c, gid) { nav.serverInfo = null } }
        nav.invite?.let { code -> InviteSheet(c, code) { nav.invite = null } }
        c.modal?.let { md -> BotModalSheet(c, md) }
        c.mfaAsk?.let { ask -> MfaDialog(c, ask) }
        if (ShareInbox.waiting && c.ready) {
            BackHandler { ShareInbox.clear() }
            SharePicker(c) { id ->
                ShareInbox.target = id
                nav.home()
                nav.openChannel(id)
            }
        }
    }
}

@Composable
private fun RouteContent(c: DiscordClient, route: String?, arg: String, nav: Nav, pickChat: Boolean) {
    when {
        route == null -> if (pickChat) Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) { Text("Pick a chat", color = MaterialTheme.colorScheme.onSurfaceVariant) } else if (c.prefs.homeLayout == "hub") HubHome(c) else BrowseScreen(c)
        route.startsWith("server/") -> ServerScreen(c, arg)
        route == "servers" -> AllServersScreen(c)
        route == "jump" -> JumpScreen(c)
        route.startsWith("chat/") -> ChatScreen(c, arg, onBack = { nav.back() })
        route == "mentions" -> MentionsScreen(c)
        route.startsWith("search/") -> SearchScreen(c, arg)
        route.startsWith("members/") -> MembersScreen(c, arg)
        route.startsWith("pins/") -> PinsScreen(c, arg)
        route.startsWith("forum/") -> ForumScreen(c, arg)
        route.startsWith("threads/") -> ThreadsScreen(c, arg)
        route == "friends" -> FriendsScreen(c)
        route == "saved" -> SavedScreen(c)
        route.startsWith("media/") -> MediaScreen(c, arg)
        route == "settings" -> SettingsScreen(c)
        route == "appearance" -> AppearanceScreen(c)
        route == "plugins" -> PluginsScreen(c)
        route.startsWith("plugin/") -> PluginPageScreen(c, arg)
        route == "account" -> AccountScreen(c)
        route == "privacy" -> PrivacyScreen(c)
        route == "devices" -> DevicesScreen(c)
        route == "voice" -> VoiceSettingsScreen(c)
        route == "connections" -> ConnectionsScreen(c)
        route == "requests" -> RequestsScreen(c)
        route == "me" -> MyProfileScreen(c)
        route.startsWith("browse/") -> BrowseChannelsScreen(c, arg)
        route.startsWith("manage/") -> ServerSettingsScreen(c, arg)
        route.startsWith("role/") -> RoleEditorScreen(c, arg)
        route.startsWith("editch/") -> ChannelEditorScreen(c, arg)
        route.startsWith("bans/") -> BansScreen(c, arg)
        route.startsWith("audit/") -> AuditLogScreen(c, arg)
        route.startsWith("automod/") -> AutoModScreen(c, arg)
        route.startsWith("amrule/") -> AutoModRuleScreen(c, arg)
        route.startsWith("webhooks/") -> WebhooksScreen(c, arg)
        else -> if (c.prefs.homeLayout == "hub") HubHome(c) else BrowseScreen(c)
    }
}

/** Shows the last crash so it can be copied and sent. */
@Composable
private fun CrashScreen(text: String, onContinue: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    Scaffold { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (text.startsWith("Froze")) "Librecord froze last time" else "Librecord crashed last time",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                "Copy the report below and send it, so the crash can be fixed.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                Modifier.weight(1f).fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text,
                    Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { clipboard.setText(AnnotatedString(text)) }) { Text("Copy report") }
                OutlinedButton(onClick = onContinue) { Text("Continue") }
            }
        }
    }
}
