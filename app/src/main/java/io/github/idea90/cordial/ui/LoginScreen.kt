package io.github.idea90.cordial.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.idea90.cordial.R
import io.github.idea90.cordial.net.Auth
import io.github.idea90.cordial.net.HttpException
import io.github.idea90.cordial.net.LoginResult
import io.github.idea90.cordial.net.Rest
import kotlinx.coroutines.launch
import org.json.JSONObject

private enum class MfaKind(val api: String) { TOTP("totp"), SMS("sms"), BACKUP("backup") }

/** Cordial's own sign-in: email or phone and password, then a two-factor code if the account has one. */
@Composable
fun LoginScreen(userAgent: String, onToken: (String) -> Unit, onCancel: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val auth = remember { Auth(userAgent) }

    var login by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var captcha by remember { mutableStateOf<LoginResult.Captcha?>(null) }
    var mfa by remember { mutableStateOf<LoginResult.Mfa?>(null) }
    var mfaKind by remember { mutableStateOf(MfaKind.TOTP) }
    var code by remember { mutableStateOf("") }
    var smsNote by remember { mutableStateOf<String?>(null) }
    var showToken by remember { mutableStateOf(false) }

    fun handle(r: LoginResult) {
        when (r) {
            is LoginResult.Success -> onToken(r.token)
            is LoginResult.Mfa -> {
                mfa = r
                code = ""
                mfaKind = if (r.totp) MfaKind.TOTP else if (r.sms) MfaKind.SMS else MfaKind.BACKUP
            }
            is LoginResult.Captcha -> captcha = r
            is LoginResult.Failed -> error = r.message
        }
    }

    fun submitLogin(captchaKey: String? = null, rqtoken: String? = null) {
        if (busy || login.isBlank() || password.isEmpty()) return
        busy = true
        error = null
        scope.launch {
            handle(auth.login(login.trim(), password, captchaKey, rqtoken))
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
                    smsNote = if (phone != null) "We sent a code to $phone." else "Discord sent you a code by text."
                }
                .onFailure { error = it.message ?: "Couldn't send a text." }
            busy = false
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    )

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(
            Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(0xFF16233D)),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.requiredSize(100.dp))
                }
                Spacer(Modifier.height(20.dp))
                if (onCancel != null) {
                    androidx.activity.compose.BackHandler(onBack = onCancel)
                    TextButton(onClick = onCancel) { Text("Cancel adding an account") }
                }

                val m = mfa
                if (m == null) {
                    Text("Welcome back", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Sign in with your Discord account.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(28.dp))
                    OutlinedTextField(
                        value = login,
                        onValueChange = { login = it },
                        label = { Text("Email or phone number") },
                        singleLine = true,
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "Hide" else "Show") }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submitLogin() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ErrorLine(error)
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { submitLogin() },
                        enabled = !busy && login.isNotBlank() && password.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Log in", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { showToken = true }) { Text("Sign in with a token instead") }
                } else {
                    Text("Two-factor code", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        when (mfaKind) {
                            MfaKind.TOTP -> "Enter the 6-digit code from your authenticator app."
                            MfaKind.SMS -> smsNote ?: "Enter the code Discord texted you."
                            MfaKind.BACKUP -> "Enter one of your 8-character backup codes."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(Modifier.height(24.dp))
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.take(12) },
                        label = { Text(if (mfaKind == MfaKind.BACKUP) "Backup code" else "Code") },
                        singleLine = true,
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (mfaKind == MfaKind.BACKUP) KeyboardType.Ascii else KeyboardType.NumberPassword,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(onGo = { submitCode() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ErrorLine(error)
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { submitCode() },
                        enabled = !busy && code.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Verify", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        if (m.totp && mfaKind != MfaKind.TOTP) {
                            TextButton(onClick = { mfaKind = MfaKind.TOTP; code = ""; error = null }) { Text("Use my authenticator app") }
                        }
                        if (m.sms && mfaKind != MfaKind.SMS) {
                            TextButton(onClick = { textMe() }, enabled = !busy) { Text("Text me a code instead") }
                        }
                        if (m.backup && mfaKind != MfaKind.BACKUP) {
                            TextButton(onClick = { mfaKind = MfaKind.BACKUP; code = ""; error = null }) { Text("Use a backup code") }
                        }
                        TextButton(onClick = { mfa = null; code = ""; error = null; smsNote = null }) { Text("Back") }
                    }
                }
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
                submitLogin(key, c.rqtoken)
            },
            onCancel = {
                captcha = null
                error = "Discord needs the captcha solved before you can sign in."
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
private fun CaptchaDialog(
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
