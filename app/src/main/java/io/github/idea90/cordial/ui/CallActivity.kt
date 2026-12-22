package io.github.idea90.cordial.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.idea90.cordial.CordialApp
import io.github.idea90.cordial.notify.Notifier

/**
 * An incoming call, then the call itself. It's separate from [MainActivity] because it shows over
 * the phone's lock screen, where nothing else of yours (chats, friends) may appear.
 */
class CallActivity : ComponentActivity() {
    /** The call to answer as soon as the screen is up, from the notification's Answer button. */
    private var answer by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as CordialApp
        // Android ended the app since the call came in: the call is no longer known.
        if (!app.clientBuilt) { finish(); return }
        val c = app.client
        if (savedInstanceState == null) take(intent)
        setContent {
            CordialTheme(c.prefs) {
                val incoming = c.calls.incoming
                val status = c.voice.status
                val answerCall = rememberCallStarter(c)
                LaunchedEffect(answer) {
                    val id = answer ?: return@LaunchedEffect
                    answer = null
                    // Only if it's still ringing, so an old notification can't start a call.
                    if (c.calls.incoming == id) answerCall(id)
                }
                androidx.compose.animation.Crossfade(incoming to (status != null), label = "call") { (ringing, inCall) ->
                    if (ringing != null) IncomingCallScreen(c, ringing, onAnswer = { answerCall(ringing) })
                    else if (inCall) CallScreen(c, onMinimize = { finish() })
                }
                if (incoming == null && status == null && answer == null) LaunchedEffect(Unit) { finish() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent?) {
        if (intent?.action == ACTION_ANSWER) answer = intent.getStringExtra(Notifier.EXTRA_CHANNEL)
    }

    companion object {
        const val ACTION_ANSWER = "io.github.idea90.cordial.ANSWER"
    }
}
