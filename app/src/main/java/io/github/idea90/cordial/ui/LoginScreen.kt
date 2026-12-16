package io.github.idea90.cordial.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.idea90.cordial.R
import io.github.idea90.cordial.net.Auth
import io.github.idea90.cordial.net.HttpException
import io.github.idea90.cordial.net.LoginResult
import io.github.idea90.cordial.net.QrCode
import io.github.idea90.cordial.net.QrState
import io.github.idea90.cordial.net.RemoteAuth
import io.github.idea90.cordial.net.Rest
import kotlinx.coroutines.launch
import org.json.JSONObject

private enum class MfaKind(val api: String) { TOTP("totp"), SMS("sms"), BACKUP("backup") }

private enum class Page { Welcome, Login, Qr, Signup }

// The deep blue of the Duet logo, used for every sign-in header.
internal val Hdr = Color(0xFF16233D)
internal val HOn = Color(0xFFEAF1FF)
internal val HMu = Color(0xFFB9C6E0)

/**
 * Librecord's own sign-in: a welcome page, email or phone and password, a QR code to scan with
 * the Discord app, a token, two-factor codes, and a hand-off to Discord's site to make a new account.
 */
@Composable
fun LoginScreen(userAgent: String, onToken: (String) -> Unit, onCancel: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val auth = remember { Auth(userAgent) }
    val uri = LocalUriHandler.current

    var stack by remember { mutableStateOf(listOf(if (onCancel != null) Page.Login else Page.Welcome)) }
    val page = stack.last()
    var login by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var captcha by remember { mutableStateOf<LoginResult.Captcha?>(null) }
    var captchaForReset by remember { mutableStateOf(false) }
    var mfa by remember { mutableStateOf<LoginResult.Mfa?>(null) }
    var mfaKind by remember { mutableStateOf(MfaKind.TOTP) }
    var code by remember { mutableStateOf("") }
    var smsNote by remember { mutableStateOf<String?>(null) }
    var showToken by remember { mutableStateOf(false) }

    fun go(p: Page) {
        error = null
        info = null
        stack = stack + p
    }

    fun back() {
        error = null
        info = null
        when {
            mfa != null -> { mfa = null; code = ""; smsNote = null }
            stack.size > 1 -> stack = stack.dropLast(1)
            else -> onCancel?.invoke()
        }
    }

    fun toLogin() {
        error = null
        info = null
        stack = if (Page.Login in stack) stack.subList(0, stack.indexOf(Page.Login) + 1) else stack.dropLast(1) + Page.Login
    }

    BackHandler(enabled = mfa != null || stack.size > 1 || onCancel != null) { back() }

    fun handle(r: LoginResult) {
        when (r) {
            is LoginResult.Success -> onToken(r.token)
            is LoginResult.Mfa -> {
                mfa = r
                code = ""
                mfaKind = if (r.totp) MfaKind.TOTP else if (r.sms) MfaKind.SMS else MfaKind.BACKUP
            }
            is LoginResult.Captcha -> { captchaForReset = false; captcha = r }
            is LoginResult.Failed -> error = r.message
        }
    }

    fun submitLogin(captchaKey: String? = null, rqtoken: String? = null) {
        if (busy || login.isBlank() || password.isEmpty()) return
        busy = true
        error = null
        info = null
        scope.launch {
            handle(auth.login(login.trim(), password, captchaKey, rqtoken))
            busy = false
        }
    }

    fun resetPassword(captchaKey: String? = null, rqtoken: String? = null) {
        if (busy) return
        if (login.isBlank()) {
            error = "Type your email or phone number first, then tap this again."
            return
        }
        busy = true
        error = null
        info = null
        scope.launch {
            when (val r = auth.forgot(login.trim(), captchaKey, rqtoken)) {
                is LoginResult.Success -> info = "Discord emailed you a link to reset your password."
                is LoginResult.Captcha -> { captchaForReset = true; captcha = r }
                is LoginResult.Failed -> error = r.message
                is LoginResult.Mfa -> error = "Discord didn't send a reset link. Try again on discord.com."
            }
            busy = false
        }
    }

    fun submitCode() {
        val m = mfa ?: return
        val c = code.trim().replace(" ", "").replace("-", "")
        if (busy || c.isEmpty()) return
        busy = true
        error = null
        scope.launch {
            handle(auth.mfa(mfaKind.api, c, m.ticket))
            busy = false
        }
    }

    fun textMe() {
        val m = mfa ?: return
        busy = true
        error = null
        scope.launch {
            auth.sendSms(m.ticket)
                .onSuccess { phone ->
                    mfaKind = MfaKind.SMS
                    code = ""
                    smsNote = if (phone != null) "Discord texted a code to $phone." else "Discord texted you a code."
                }
                .onFailure { error = it.message ?: "Couldn't send a text." }
            busy = false
        }
    }

    val scheme = MaterialTheme.colorScheme
    val canGoBack = mfa != null || stack.size > 1 || onCancel != null

    Surface(Modifier.fillMaxSize(), color = scheme.background) {
        val m = mfa
        when {
            m != null -> AuthPage(
                headerHeight = 360.dp,
                onBack = { back() },
                header = {
                    ShapeBadge(Shapes2.Clover, Color(0xFF2A4F93), Icons2.Shield, 64.dp, 28.dp)
                    Text(
                        "Two-factor code",
                        color = HOn, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    Text(
                        when (mfaKind) {
                            MfaKind.TOTP -> "Enter the 6-digit code from your authenticator app."
                            MfaKind.SMS -> smsNote ?: "Enter the code Discord texted you."
                            MfaKind.BACKUP -> "Enter one of your 8-character backup codes."
                        },
                        color = HMu, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                },
            ) {
                if (mfaKind == MfaKind.BACKUP) {
                    AuthField(
                        value = code, onChange = { code = it.take(12) }, label = "Backup code", icon = Icons2.Key,
                        enabled = !busy,
                        keyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Go),
                        actions = KeyboardActions(onGo = { submitCode() }),
                    )
                } else {
                    CodeBoxes(code, enabled = !busy, onDone = { submitCode() }) {
                        code = it
                        if (it.length == 6) submitCode()
                    }
                }
                ErrorLine(error)
                Pill("Verify", onClick = { submitCode() }, enabled = !busy && code.isNotBlank(), busy = busy)
                val others = buildList {
                    if (m.totp && mfaKind != MfaKind.TOTP) add(Triple("Use my authenticator app", Icons2.Shield) { mfaKind = MfaKind.TOTP; code = ""; error = null })
                    if (m.sms && mfaKind != MfaKind.SMS) add(Triple("Text me a code instead", Icons2.Chat) { textMe() })
                    if (m.backup && mfaKind != MfaKind.BACKUP) add(Triple("Use a backup code", Icons2.Key) { mfaKind = MfaKind.BACKUP; code = ""; error = null })
                }
                if (others.isNotEmpty()) {
                    Text("Other ways", color = scheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp, top = 12.dp))
                    for ((label, icon, act) in others) {
                        Row(
                            Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(20.dp)).background(scheme.surfaceContainer)
                                .clickable(enabled = !busy, onClick = act).padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp))
                            Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            page == Page.Welcome -> Column(Modifier.fillMaxSize()) {
                AuthHeader(Modifier.weight(1f), onBack = if (canGoBack) ({ back() }) else null) {
                    DuetLogo(96.dp)
                    Text(
                        "Librecord",
                        color = HOn, fontSize = 44.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp,
                        modifier = Modifier.padding(top = 22.dp),
                    )
                    Text(
                        "Your Discord servers, friends and messages, made for your phone.",
                        color = HMu, fontSize = 17.sp, lineHeight = 24.sp,
                        modifier = Modifier.padding(top = 8.dp).widthIn(max = 320.dp),
                    )
                    Row(Modifier.padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ShapeBadge(Shapes2.Cookie, Color(0xFF2A4F93), Icons2.Chat, 48.dp, 22.dp)
                        ShapeBadge(Shapes2.Clover, Color(0xFF1F5A53), Icons2.People, 48.dp, 22.dp)
                        ShapeBadge(Shapes2.Sunny, Color(0xFF6A2A40), Icons2.At, 48.dp, 22.dp)
                        ShapeBadge(Shapes2.Squircle, Color(0xFF6B4F1D), Icons2.Bell, 48.dp, 22.dp)
                        Text("Works with your\nDiscord account", color = HMu, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                Column(
                    Modifier.widthIn(max = 480.dp).fillMaxWidth().align(Alignment.CenterHorizontally)
                        .navigationBarsPadding().padding(start = 22.dp, end = 22.dp, top = 28.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Pill("Log in", onClick = { go(Page.Login) })
                    Pill("Create a Discord account", onClick = { go(Page.Signup) }, kind = 1, icon = Icons2.OpenInNew)
                    Text(
                        "New accounts are made on Discord's own site, then you log in here.",
                        color = scheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            }

            page == Page.Login -> AuthPage(
                headerHeight = 320.dp,
                onBack = if (canGoBack) ({ back() }) else null,
                trailing = { DuetLogo(48.dp) },
                header = {
                    Text(if (onCancel != null) "Add another account" else "Welcome back", color = HMu, fontSize = 15.sp)
                    Text("Log in to\nDiscord", color = HOn, fontSize = 38.sp, lineHeight = 44.sp, fontWeight = FontWeight.ExtraBold)
                },
            ) {
                AuthField(
                    value = login, onChange = { login = it }, label = "Email or phone number", icon = Icons2.Mail,
                    enabled = !busy,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                )
                AuthField(
                    value = password, onChange = { password = it }, label = "Password", icon = Icons2.Lock,
                    enabled = !busy,
                    visual = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) Icons2.EyeOff else Icons2.Eye,
                                contentDescription = if (showPassword) "Hide password" else "Show password",
                                tint = scheme.onSurfaceVariant,
                            )
                        }
                    },
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    actions = KeyboardActions(onGo = { submitLogin() }),
                )
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    TextButton(onClick = { resetPassword() }, enabled = !busy) {
                        Text("Forgot your password?", fontWeight = FontWeight.SemiBold)
                    }
                }
                info?.let {
                    Text(it, color = scheme.primary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                ErrorLine(error)
                Pill("Log in", onClick = { submitLogin() }, enabled = !busy && login.isNotBlank() && password.isNotEmpty(), busy = busy)
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    HorizontalDivider(Modifier.weight(1f), color = scheme.outlineVariant)
                    Text("or", color = scheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
                    HorizontalDivider(Modifier.weight(1f), color = scheme.outlineVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WayTile("QR code", Shapes2.Cookie, Color(0xFF2A4F93), Icons2.Qr, Modifier.weight(1f)) { go(Page.Qr) }
                    WayTile("Token", Shapes2.Clover, Color(0xFF1F5A53), Icons2.Key, Modifier.weight(1f)) { showToken = true }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text("No account?", color = scheme.onSurfaceVariant, fontSize = 14.sp)
                    TextButton(onClick = { go(Page.Signup) }) { Text("Create one on Discord", fontWeight = FontWeight.Bold) }
                }
            }

            page == Page.Qr -> QrPage(userAgent, onToken = onToken, onBack = { back() })

            else -> AuthPage(
                headerHeight = 320.dp,
                onBack = { back() },
                header = {
                    Text("New to Discord?", color = HMu, fontSize = 15.sp)
                    Text("Make your\naccount", color = HOn, fontSize = 38.sp, lineHeight = 44.sp, fontWeight = FontWeight.ExtraBold)
                },
            ) {
                StepCard(1, Shapes2.Cookie, Color(0xFF2A4F93), "Sign up on Discord", "Opens discord.com in your browser. Pick a username, add your email and solve their check.")
                StepCard(2, Shapes2.Clover, Color(0xFF1F5A53), "Confirm your email", "Discord sends you a link. Tap it, then come back here.")
                StepCard(3, Shapes2.Sunny, Color(0xFF4A3770), "Log in to Librecord", "Use the email and password you just made.")
                ErrorLine(error)
                Spacer(Modifier.height(4.dp))
                Pill("Open Discord sign-up", icon = Icons2.OpenInNew, onClick = {
                    runCatching { uri.openUri("https://discord.com/register") }
                        .onFailure { error = "No browser on this phone could open Discord's sign-up page." }
                })
                Pill("I already have an account", kind = 2, height = 56.dp, onClick = { toLogin() })
            }
        }
    }

    captcha?.let { c ->
        CaptchaDialog(
            siteKey = c.siteKey,
            rqdata = c.rqdata,
            userAgent = userAgent,
            onSolved = { key ->
                captcha = null
                if (captchaForReset) resetPassword(key, c.rqtoken) else submitLogin(key, c.rqtoken)
            },
            onCancel = {
                captcha = null
                error = "Discord needs the captcha solved before it can go on."
            },
        )
    }

    if (showToken) {
        TokenDialog(
            userAgent = userAgent,
            onToken = { showToken = false; onToken(it) },
            onDismiss = { showToken = false },
        )
    }
}

/** Log in by scanning a code with the Discord app on another phone. */
@Composable
private fun QrPage(userAgent: String, onToken: (String) -> Unit, onBack: () -> Unit) {
    var state by remember { mutableStateOf<QrState>(QrState.Connecting) }
    val remote = remember { RemoteAuth(userAgent) { state = it } }
    DisposableEffect(remote) {
        remote.start()
        onDispose { remote.close() }
    }
    LaunchedEffect(state) {
        (state as? QrState.Done)?.let { onToken(it.token) }
    }
    val scheme = MaterialTheme.colorScheme
    AuthPage(
        headerHeight = 300.dp,
        onBack = onBack,
        header = {
            Text("Log in with a QR code", color = HOn, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "Scan it with the Discord app on another phone where you're logged in.",
                color = HMu, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 6.dp),
            )
        },
    ) {
        Box(
            Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp).size(264.dp)
                .clip(RoundedCornerShape(28.dp)).background(HOn),
            contentAlignment = Alignment.Center,
        ) {
            when (val s = state) {
                is QrState.Code -> QrImage(s.url, Modifier.size(220.dp))
                is QrState.Scanned -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                    IconOrInitials(s.avatarUrl, s.name, 76.dp, Shapes2.Cookie)
                    Text(s.name, color = Hdr, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                    Text(
                        "Tap \"Yes, log me in\" on your other phone.",
                        color = Hdr.copy(alpha = 0.75f), fontSize = 14.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                is QrState.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                    Text(s.message, color = Hdr, fontSize = 15.sp, textAlign = TextAlign.Center)
                    Button(
                        onClick = { remote.retry() },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Hdr, contentColor = HOn),
                        modifier = Modifier.padding(top = 14.dp),
                    ) { Text("Get a new code", fontWeight = FontWeight.SemiBold) }
                }
                else -> CircularProgressIndicator(color = Hdr)
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(scheme.surfaceContainer).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            listOf(
                "Open Discord on your other phone",
                "Go to Settings, then Scan QR Code",
                "Point it here and tap Yes, log me in",
            ).forEachIndexed { i, t ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = scheme.primary, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Text(t, fontSize = 14.sp)
                }
            }
        }
        Text(
            "The code refreshes every 2 minutes.",
            color = scheme.onSurfaceVariant, fontSize = 13.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun QrImage(url: String, modifier: Modifier) {
    val qr = remember(url) { QrCode.encode(url) }
    Canvas(modifier) {
        val cell = size.minDimension / qr.size
        for (y in 0 until qr.size) {
            for (x in 0 until qr.size) {
                if (qr.get(x, y)) {
                    drawRect(Hdr, topLeft = Offset(x * cell, y * cell), size = Size(cell + 0.6f, cell + 0.6f))
                }
            }
        }
    }
}

/** A sign-in page: the blue header, then the form below it, scrolling together. */
@Composable
private fun AuthPage(
    headerHeight: Dp,
    onBack: (() -> Unit)?,
    trailing: @Composable () -> Unit = {},
    header: @Composable ColumnScope.() -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        AuthHeader(Modifier.height(headerHeight), onBack, trailing, header)
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().align(Alignment.CenterHorizontally)
                .navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = body,
        )
    }
}

@Composable
private fun AuthHeader(
    modifier: Modifier,
    onBack: (() -> Unit)?,
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp)).background(Hdr)) {
        Blob(Shapes2.Cookie, 220.dp, Color(0xFF1D3A70), 0.9f, Modifier.align(Alignment.TopEnd).offset(x = 70.dp, y = (-60).dp))
        Blob(Shapes2.Clover, 150.dp, Color(0xFF22457F), 0.7f, Modifier.align(Alignment.BottomStart).offset(x = (-50).dp, y = 40.dp))
        Blob(Shapes2.Sunny, 70.dp, Color(0xFF2A4F93), 0.9f, Modifier.align(Alignment.BottomEnd).offset(x = (-24).dp, y = (-44).dp))
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 26.dp, end = 26.dp, top = 12.dp, bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(HOn.copy(alpha = 0.12f)).clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = HOn) }
                }
                Spacer(Modifier.weight(1f))
                trailing()
            }
            Spacer(Modifier.weight(1f))
            content()
        }
    }
}

@Composable
internal fun Blob(shape: Shape, size: Dp, color: Color, alpha: Float, modifier: Modifier) {
    Box(modifier.size(size).alpha(alpha).clip(shape).background(color))
}

@Composable
internal fun DuetLogo(size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(Hdr), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.requiredSize(size * 1.5f))
    }
}

@Composable
internal fun ShapeBadge(shape: Shape, color: Color, icon: ImageVector, size: Dp, iconSize: Dp, tint: Color = HOn) {
    Box(Modifier.size(size).clip(shape).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** kind 0 is the main blue button, 1 a softer filled one, 2 an outlined one. */
@Composable
private fun Pill(
    text: String,
    onClick: () -> Unit,
    kind: Int = 0,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    height: Dp = 60.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val m = Modifier.fillMaxWidth().height(height)
    val inner: @Composable () -> Unit = {
        if (busy) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = scheme.onPrimary)
        } else {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }
    when (kind) {
        2 -> OutlinedButton(onClick = onClick, enabled = enabled, shape = CircleShape, modifier = m) { inner() }
        1 -> Button(
            onClick = onClick, enabled = enabled, shape = CircleShape, modifier = m,
            colors = ButtonDefaults.buttonColors(containerColor = scheme.surfaceContainerHigh, contentColor = scheme.onSurface),
        ) { inner() }
        else -> Button(onClick = onClick, enabled = enabled, shape = CircleShape, modifier = m) { inner() }
    }
}

@Composable
private fun AuthField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    keyboard: KeyboardOptions,
    actions: KeyboardActions = KeyboardActions.Default,
    visual: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        trailingIcon = trailing,
        singleLine = true,
        enabled = enabled,
        shape = RoundedCornerShape(22.dp),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = scheme.outlineVariant,
            unfocusedContainerColor = scheme.surfaceContainer,
            focusedContainerColor = scheme.surfaceContainer,
            disabledContainerColor = scheme.surfaceContainer,
            focusedLeadingIconColor = scheme.primary,
        ),
        visualTransformation = visual,
        keyboardOptions = keyboard,
        keyboardActions = actions,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
    )
}

/** Six boxes for a 6-digit code; typing goes into one hidden field behind them. */
@Composable
private fun CodeBoxes(value: String, enabled: Boolean, onDone: () -> Unit, onChange: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BasicTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(6)) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onDone() }),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        decorationBox = { inner ->
            Box {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 0 until 6) {
                        if (i == 3) Spacer(Modifier.width(8.dp))
                        val current = i == value.length.coerceAtMost(5)
                        val box = RoundedCornerShape(20.dp)
                        Box(
                            Modifier.weight(1f).height(64.dp).clip(box).background(scheme.surfaceContainer)
                                .border(if (current) 2.dp else 1.dp, if (current) scheme.primary else scheme.outlineVariant, box),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(value.getOrNull(i)?.toString() ?: "", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
                Box(Modifier.matchParentSize().alpha(0f)) { inner() }
            }
        },
    )
}

@Composable
private fun WayTile(label: String, shape: Shape, color: Color, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(88.dp).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ShapeBadge(shape, color, icon, 40.dp, 20.dp)
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun StepCard(n: Int, shape: Shape, color: Color, title: String, sub: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(48.dp).clip(shape).background(color), contentAlignment = Alignment.Center) {
            Text("$n", color = HOn, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun ErrorLine(error: String?) {
    if (error != null) {
        Text(
            error,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
    }
}

/**
 * Shows only Discord's captcha (hCaptcha) so you can solve it. The page is given discord.com
 * as its address because the captcha only loads for the site it belongs to.
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
internal fun CaptchaDialog(
    siteKey: String,
    rqdata: String?,
    userAgent: String,
    onSolved: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val html = remember(siteKey, rqdata) {
        """
        <!doctype html><html><head>
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;background:#151A22;color:#9AA3B2;font-family:sans-serif}
        #c{display:flex;justify-content:center;padding:16px 0}</style>
        <script>
          var SITEKEY = ${JSONObject.quote(siteKey)};
          var RQDATA = ${if (rqdata != null) JSONObject.quote(rqdata) else "null"};
          function ready(){
            var id = hcaptcha.render('c', {
              sitekey: SITEKEY, theme: 'dark',
              callback: function(t){ CordialCaptcha.done(t); },
              'error-callback': function(e){ CordialCaptcha.fail(String(e)); }
            });
            if (RQDATA) hcaptcha.setData(id, { rqdata: RQDATA });
          }
        </script>
        <script src="https://js.hcaptcha.com/1/api.js?render=explicit&onload=ready" async defer></script>
        </head><body><div id="c"></div></body></html>
        """.trimIndent()
    }
    var failed by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.padding(16.dp).widthIn(max = 420.dp).fillMaxWidth(),
        ) {
            Column(Modifier.padding(vertical = 16.dp)) {
                Text(
                    "Quick check from Discord",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Text(
                    "Solve the captcha to finish signing in.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(520.dp),
                    factory = { ctx ->
                        val main = Handler(Looper.getMainLooper())
                        WebView(ctx).apply {
                            setBackgroundColor(0xFF151A22.toInt())
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString = userAgent
                            addJavascriptInterface(object {
                                @JavascriptInterface
                                fun done(token: String) { main.post { onSolved(token) } }

                                @JavascriptInterface
                                fun fail(reason: String) { main.post { failed = reason } }
                            }, "CordialCaptcha")
                            loadDataWithBaseURL("https://discord.com/login", html, "text/html", "utf-8", null)
                        }
                    },
                    onRelease = { it.destroy() },
                )
                failed?.let {
                    Text(
                        "The captcha had a problem ($it). Cancel and try again.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
                TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End).padding(end = 8.dp)) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun TokenDialog(userAgent: String, onToken: (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sign in with a token") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                ErrorLine(error)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && text.isNotBlank(),
                onClick = {
                    val t = text.trim().trim('"')
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            Rest(t, userAgent).me()
                            onToken(t)
                        } catch (e: HttpException) {
                            error = if (e.code == 401) "That token doesn't work." else "Discord answered ${e.code}."
                        } catch (e: Exception) {
                            error = "Couldn't reach Discord. Check your connection."
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text("Sign in") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Forgets any web data (captcha cookies) so the next sign-in starts clean. */
fun clearWebSession() {
    CookieManager.getInstance().removeAllCookies(null)
    WebStorage.getInstance().deleteAllData()
}
