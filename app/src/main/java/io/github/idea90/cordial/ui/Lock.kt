package io.github.idea90.cordial.ui

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import io.github.idea90.cordial.data.Prefs

/** True when this phone has a fingerprint or face unlock set up. */
@Suppress("DEPRECATION")
fun canUseBiometric(context: Context): Boolean = runCatching {
    val bm = context.getSystemService(BiometricManager::class.java) ?: return false
    val r = if (Build.VERSION.SDK_INT >= 30) bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) else bm.canAuthenticate()
    r == BiometricManager.BIOMETRIC_SUCCESS
}.getOrDefault(false)

private fun askBiometric(context: Context, onOk: () -> Unit) {
    runCatching {
        val exec = context.mainExecutor
        val b = BiometricPrompt.Builder(context)
            .setTitle("Unlock Librecord")
            .setNegativeButton("Use PIN", exec) { _, _ -> }
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
        b.build().authenticate(CancellationSignal(), exec, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onOk()
        })
    }
}

/** Covers the app until you type your PIN or use your fingerprint. */
@Composable
fun LockScreen(p: Prefs, onUnlock: () -> Unit) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val bio = p.lockBiometric && canUseBiometric(context)
    LaunchedEffect(Unit) { if (bio) askBiometric(context, onUnlock) }
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().background(scheme.surface).systemBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(64.dp).background(scheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = scheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(16.dp))
        Text("Librecord is locked", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(
            if (wrong) "That PIN isn't right." else "Enter your PIN",
            color = if (wrong) scheme.error else scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(16.dp)) {
            repeat(pin.length.coerceAtLeast(4)) { i ->
                Box(
                    Modifier.size(14.dp).background(
                        if (i < pin.length) scheme.primary else scheme.surfaceContainerHighest, CircleShape
                    )
                )
            }
        }
        Spacer(Modifier.weight(1f))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", if (bio) "bio" else "", "0", "del")
        for (row in keys.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                for (k in row) {
                    if (k.isEmpty()) {
                        Spacer(Modifier.size(76.dp))
                        continue
                    }
                    Surface(
                        onClick = {
                            when (k) {
                                "del" -> { pin = pin.dropLast(1); wrong = false }
                                "bio" -> askBiometric(context, onUnlock)
                                else -> if (pin.length < 12) {
                                    pin += k
                                    wrong = false
                                    if (pin.length >= 4 && p.checkPin(pin)) onUnlock()
                                    else if (pin.length >= 12) { wrong = true; pin = "" }
                                }
                            }
                        },
                        shape = CircleShape,
                        color = if (k == "del" || k == "bio") scheme.surface else scheme.surfaceContainerHigh,
                        modifier = Modifier.size(76.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            when (k) {
                                "del" -> Text("⌫", fontSize = 22.sp, color = scheme.onSurfaceVariant)
                                "bio" -> Text("Fingerprint", style = MaterialTheme.typography.labelSmall, color = scheme.primary)
                                else -> Text(k, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
        TextButton(
            onClick = { if (pin.isNotEmpty()) { wrong = !p.checkPin(pin); if (!wrong) onUnlock() else pin = "" } },
            enabled = pin.length >= 4,
            modifier = Modifier.padding(top = 8.dp),
        ) { Text("Unlock") }
        Spacer(Modifier.height(16.dp))
    }
}

/** Sets a new PIN: type it, then type it again. */
@Composable
fun SetPinDialog(onSave: (String) -> Unit, onClose: () -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val ok = first.length in 4..12 && first == second
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Set a PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "4 to 12 digits. If you forget it, you'll have to clear Librecord's data and sign in again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val opts = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                OutlinedTextField(
                    first, { v -> first = v.filter { it.isDigit() }.take(12) }, label = { Text("PIN") },
                    singleLine = true, keyboardOptions = opts, visualTransformation = PasswordVisualTransformation(),
                )
                OutlinedTextField(
                    second, { v -> second = v.filter { it.isDigit() }.take(12) }, label = { Text("PIN again") },
                    singleLine = true, keyboardOptions = opts, visualTransformation = PasswordVisualTransformation(),
                    isError = second.length >= first.length && second.isNotEmpty() && second != first,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(first) }, enabled = ok) { Text("Save") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
