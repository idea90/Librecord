package io.github.idea90.cordial.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.idea90.cordial.net.HttpException
import io.github.idea90.cordial.net.Rest
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray

/** Hooks the page's requests so the token is caught the moment Discord uses it. */
private const val HOOK_JS = """
(function(){
  if (window.__cordialHooked) return; window.__cordialHooked = true;
  function report(v){ try { if (v && typeof v === 'string' && v.length > 20) CordialBridge.onToken(v); } catch(e){} }
  var set = XMLHttpRequest.prototype.setRequestHeader;
  XMLHttpRequest.prototype.setRequestHeader = function(k, v){
    try { if (k && String(k).toLowerCase() === 'authorization') report(v); } catch(e){}
    return set.apply(this, arguments);
  };
  var f = window.fetch;
  if (f) window.fetch = function(i, o){
    try {
      var h = o && o.headers;
      if (h) report(h.Authorization || h.authorization || (h.get && h.get('Authorization')));
    } catch(e){}
    return f.apply(this, arguments);
  };
})();
"""

/** Reads the token Discord's web app keeps after signing in. */
private const val READ_JS = """
(function(){
  try {
    var f = document.createElement('iframe'); f.style.display = 'none';
    document.body.appendChild(f);
    var t = f.contentWindow.localStorage.getItem('token');
    f.remove();
    return t ? JSON.parse(t) : null;
  } catch(e) { return null; }
})()
"""

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun LoginScreen(userAgent: String, onToken: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showPaste by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(setOf<String>()) }

    fun tryToken(raw: String) {
        val t = raw.trim().trim('"')
        if (t.length < 20 || t in tried || checking) return
        tried = tried + t
        checking = true
        error = null
        scope.launch {
            try {
                Rest(t, userAgent).me()
                onToken(t)
            } catch (e: HttpException) {
                error = if (e.code == 401) "That sign-in didn't work. Try again." else "Discord answered ${e.code}."
            } catch (e: Exception) {
                error = "Couldn't reach Discord. Check your connection."
            } finally {
                checking = false
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Sign in to Discord", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "This is Discord's own page. Cordial keeps your sign-in on this phone only.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (checking) CircularProgressIndicator(Modifier.padding(start = 12.dp), strokeWidth = 2.dp)
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val webRef = remember { arrayOfNulls<WebView>(1) }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val main = Handler(Looper.getMainLooper())
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString = userAgent
                            addJavascriptInterface(object {
                                @JavascriptInterface
                                fun onToken(t: String) {
                                    main.post { tryToken(t) }
                                }
                            }, "CordialBridge")
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String?) {
                                    view.evaluateJavascript(HOOK_JS, null)
                                }
                            }
                            loadUrl("https://discord.com/login")
                            webRef[0] = this
                        }
                    },
                    onRelease = { web ->
                        webRef[0] = null
                        web.destroy()
                    },
                )
                // Also look for the saved token every second, in case the requests were missed.
                LaunchedEffect(Unit) {
                    while (isActive) {
                        delay(1000)
                        webRef[0]?.evaluateJavascript(READ_JS) { result ->
                            val t = runCatching { JSONArray("[$result]").optString(0) }.getOrNull()
                            if (!t.isNullOrBlank() && t != "null") tryToken(t)
                        }
                    }
                }
            }
            TextButton(onClick = { showPaste = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Sign in with a token instead")
            }
        }
    }

    if (showPaste) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPaste = false },
            title = { Text("Sign in with a token") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            },
            confirmButton = {
                TextButton(onClick = { showPaste = false; tried = tried - text.trim(); tryToken(text) }) { Text("Sign in") }
            },
            dismissButton = { TextButton(onClick = { showPaste = false }) { Text("Cancel") } },
        )
    }
}

/** Forgets the Discord web session so the next sign-in starts clean. */
fun clearWebSession() {
    CookieManager.getInstance().removeAllCookies(null)
    WebStorage.getInstance().deleteAllData()
}
