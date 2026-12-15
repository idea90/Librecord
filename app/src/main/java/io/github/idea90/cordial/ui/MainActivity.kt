package io.github.idea90.cordial.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.idea90.cordial.CordialApp
import io.github.idea90.cordial.data.DiscordClient

class MainActivity : ComponentActivity() {
    private val client: DiscordClient get() = (application as CordialApp).client

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CordialTheme {
                val c = client
                val context = LocalContext.current
                LaunchedEffect(c.notice) {
                    c.notice?.let {
                        Toast.makeText(context, it, Toast.LENGTH_LONG).show()
                        c.notice = null
                    }
                }
                if (c.token == null) {
                    LoginScreen(userAgent = (application as CordialApp).userAgent, onToken = { c.signIn(it) })
                } else {
                    Home(c)
                }
            }
        }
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
private fun Home(c: DiscordClient) {
    // "@me" means the direct messages list.
    var place by rememberSaveable { mutableStateOf("@me") }
    var openChannel by rememberSaveable { mutableStateOf<String?>(null) }

    val open = openChannel
    if (open != null) {
        BackHandler { openChannel = null }
        ChatScreen(c, open, onBack = { openChannel = null })
    } else {
        BrowseScreen(
            c,
            place = place,
            onPlace = { place = it },
            onOpenChannel = { openChannel = it },
        )
    }
}
