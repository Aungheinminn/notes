package com.aungheinmin.notes.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.PIN_LENGTH
import com.aungheinmin.notes.data.PinFlow
import com.aungheinmin.notes.data.PinMode
import com.aungheinmin.notes.data.PinResult
import com.aungheinmin.notes.data.PinStep
import com.aungheinmin.notes.data.Vault
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The same in light and dark mode, like a locked profile screen.
private val PinBackground = Color.Black
private val PinText = Color(0xFFF2F2F7)
private val PinMuted = Color(0xFF98989F)
private val PinKey = Color(0xFF1C1C1E)
private val PinAccent = Color(0xFF66A0C8)
private val PinLink = Color(0xFF8FBCE0)
private val PinError = Color(0xFFFF8A8E)
private val PinGood = Color(0xFF8FD19E)
private val PinDisabled = Color(0xFF3A3A3C)
private val TopBarHeight = 48.dp

/**
 * The full-screen PIN pad for every PIN flow. It saves the new PIN (or removes it for [PinMode.REMOVE]) before
 * calling [onDone]; a right current PIN also opens the [vault]. Forgot PIN? asks for the phone's own fingerprint or
 * screen lock and calls [onForgotVerified] once that passes; while a PIN exists the phone's lock is only ever used
 * to set a new one, never to open the notes. Setting a PIN on a vault that already exists needs it open first.
 */
@Composable
fun PinScreen(
    mode: PinMode,
    vault: Vault,
    title: String?,
    showChangedNotice: Boolean,
    onDone: () -> Unit,
    onForgotVerified: () -> Unit,
    onClose: () -> Unit,
) {
    var flow by rememberSaveable(mode) { mutableStateOf(PinFlow(mode)) }
    var digits by rememberSaveable(mode) { mutableStateOf("") }
    var error by rememberSaveable(mode) { mutableStateOf<String?>(null) }
    var outOfTries by rememberSaveable(mode) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var noScreenLock by rememberSaveable { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val step = flow.current
    // Tries are counted on disk, so a screen opened after the last one was used up starts out blocked.
    val blocked = outOfTries || (step == PinStep.CURRENT && vault.hasPin.value && vault.triesLeft == 0)

    val wrongPin = { left: Int -> context.resources.getQuantityString(R.plurals.wrong_pin, left, left) }
    fun reject(message: String) {
        error = message
        haptics.play(Buzz.Heavy)
        scope.launch {
            for (x in listOf(-14f, 14f, -10f, 10f, -5f, 0f)) shake.animateTo(x, tween(45))
        }
    }

    fun submit() {
        val (next, result) = flow.submit(digits, vault::unlockWithPin)
        flow = next
        digits = ""
        when (result) {
            PinResult.Next -> error = null
            is PinResult.Wrong -> reject(wrongPin(result.triesLeft))
            PinResult.OutOfTries -> { outOfTries = true; reject(context.getString(R.string.out_of_tries)) }
            PinResult.Mismatch -> reject(context.getString(R.string.pins_no_match))
            is PinResult.Done -> {
                when {
                    mode == PinMode.REMOVE && !vault.removePin() -> reject(context.getString(R.string.no_screen_lock))
                    else -> {
                        result.newPin?.let(vault::savePin)
                        onDone()
                    }
                }
            }
        }
    }

    fun type(key: Char) {
        if (busy || blocked) return
        if (key == '<') {
            digits = digits.dropLast(1)
            return
        }
        if (digits.length >= PIN_LENGTH) return
        if (digits.isEmpty()) error = null
        digits += key
        if (digits.length == PIN_LENGTH) {
            busy = true
            scope.launch {
                // Long enough to see the last box fill before it clears.
                delay(150)
                submit()
                busy = false
            }
        }
    }

    val verify = rememberDeviceCredentialCheck(onVerified = onForgotVerified, onNoScreenLock = { noScreenLock = true })

    val density = LocalDensity.current
    // Height of everything between the top bar and the keypad, measured so the keypad gets exactly the room left over.
    var contentHeight by remember { mutableStateOf<Dp?>(null) }

    BoxWithConstraints(Modifier.fillMaxSize().background(PinBackground).systemBarsPadding()) {
        val screenHeight = maxHeight
        val compact = screenHeight < 760.dp
        val keypadTop = if (compact) 4.dp else 8.dp
        val keypadBottom = if (compact) 12.dp else 24.dp
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().height(TopBarHeight).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val gate = mode == PinMode.UNLOCK
                IconButton(onClick = onClose) {
                    Icon(
                        if (gate) NotesIcons.Close else NotesIcons.Back,
                        contentDescription = stringResource(if (gate) R.string.close else R.string.back),
                        tint = PinText,
                    )
                }
                Text(
                    myanmarText(title.orEmpty()),
                    color = PinText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(48.dp))
            }

            // The weight stretches whatever it is on to the whole slot, so the content is measured in a column inside it.
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .onSizeChanged { contentHeight = with(density) { it.height.toDp() } },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val stepLabels = when (mode) {
                        PinMode.CHANGE -> listOf(R.string.step_current, R.string.step_new, R.string.step_confirm)
                        PinMode.CREATE -> listOf(R.string.step_create, R.string.step_confirm)
                        else -> emptyList()
                    }
                    if (stepLabels.isNotEmpty()) StepBar(stepLabels, flow.step)

                    Spacer(Modifier.height(if (compact) 12.dp else if (stepLabels.isEmpty()) 24.dp else 20.dp))
                    PinBadge(if (mode == PinMode.UNLOCK) NotesIcons.Lock else NotesIcons.Key, square = mode == PinMode.UNLOCK, size = if (compact) 56.dp else 72.dp)

                    val (heading, sub) = when (step) {
                        PinStep.CURRENT -> when (mode) {
                            PinMode.UNLOCK -> R.string.locked_notes to R.string.enter_pin_to_see
                            PinMode.REMOVE -> R.string.current_pin to R.string.current_pin_remove_sub
                            else -> R.string.current_pin to R.string.current_pin_change_sub
                        }
                        PinStep.NEW -> if (mode == PinMode.CREATE) R.string.set_up_pin_title to null else R.string.new_pin to R.string.new_pin_sub
                        PinStep.CONFIRM -> R.string.confirm_pin to R.string.confirm_pin_sub
                    }
                    Text(
                        myanmarText(stringResource(heading)),
                        color = PinText,
                        fontSize = if (compact) 20.sp else 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = if (compact) 12.dp else 20.dp),
                    )
                    if (sub != null) {
                        Text(
                            myanmarText(stringResource(sub)),
                            color = PinMuted,
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }

                    PinBoxes(digits.length, bad = error != null && digits.isEmpty(), locked = blocked, compact = compact, modifier = Modifier.padding(top = if (compact) 18.dp else 28.dp).offset { IntOffset(shake.value.dp.roundToPx(), 0) })

                    Box(Modifier.heightIn(min = 40.dp).padding(top = if (compact) 10.dp else 14.dp), contentAlignment = Alignment.TopCenter) {
                        when {
                            blocked -> PinNote(NotesIcons.Lock, stringResource(R.string.out_of_tries), PinError)
                            error != null -> Text(myanmarText(error.orEmpty()), color = PinError, fontSize = 14.sp, textAlign = TextAlign.Center)
                            showChangedNotice && step == PinStep.CURRENT ->
                                PinNote(NotesIcons.CheckBold, stringResource(R.string.pin_changed_enter), PinGood)
                            mode == PinMode.RESET && step == PinStep.NEW ->
                                PinNote(NotesIcons.CheckBold, stringResource(R.string.verified_with_phone_lock), PinGood)
                        }
                    }

                    if (step == PinStep.CURRENT && vault.hasPin.value) {
                        TextButton(
                            onClick = verify,
                            colors = if (blocked) ButtonDefaults.textButtonColors(containerColor = PinAccent.copy(alpha = 0.18f)) else ButtonDefaults.textButtonColors(),
                        ) {
                            Text(stringResource(R.string.forgot_pin), color = PinLink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            // Left out for the one frame before the content is measured, so it never shows at a wrong size first.
            contentHeight?.let { content ->
                val room = screenHeight - TopBarHeight - content - keypadTop - keypadBottom
                // Four rows of keys plus three gaps of a sixth of a key each.
                val keySize by animateDpAsState((room / 4.5f).coerceIn(52.dp, 72.dp), label = "keySize")
                Keypad(
                    enabled = !blocked,
                    keySize = keySize,
                    onKey = ::type,
                    modifier = Modifier.padding(top = keypadTop, bottom = keypadBottom).alpha(if (blocked) 0.35f else 1f),
                )
            }
        }
    }

    if (noScreenLock) {
        AlertDialog(
            onDismissRequest = { noScreenLock = false },
            title = { Text(stringResource(R.string.verify_title)) },
            text = { Text(stringResource(R.string.no_screen_lock)) },
            confirmButton = { TextButton(onClick = { noScreenLock = false }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
}

@Composable
private fun StepBar(labels: List<Int>, current: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label ->
            val on = i <= current
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (on) PinAccent else Color(0xFF3A3A3C)))
                Text(myanmarText(stringResource(label)), color = if (on) PinText else PinMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PinBadge(icon: ImageVector, square: Boolean, size: Dp) {
    Box(
        Modifier.size(size).clip(if (square) RoundedCornerShape(size / 4) else CircleShape).background(if (square) Color(0xFF3A3A3C) else PinKey),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (square) PinText else PinAccent, modifier = Modifier.size(size * 0.44f))
    }
}

@Composable
private fun PinBoxes(filled: Int, bad: Boolean, locked: Boolean, compact: Boolean, modifier: Modifier = Modifier) {
    val description = "$filled / $PIN_LENGTH"
    val shape = RoundedCornerShape(12.dp)
    Row(modifier.semantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(PIN_LENGTH) { i ->
            val color = when {
                locked -> PinDisabled
                bad -> PinError
                else -> PinText
            }
            Box(
                Modifier.size(width = if (compact) 50.dp else 56.dp, height = if (compact) 56.dp else 64.dp)
                    .clip(shape)
                    .background(if (locked) PinKey else Color.Transparent)
                    .border(2.dp, color, shape),
                contentAlignment = Alignment.Center,
            ) {
                if (i < filled) Box(Modifier.size(14.dp).clip(CircleShape).background(PinText))
            }
        }
    }
}

@Composable
private fun PinNote(icon: ImageVector, text: String, color: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(myanmarText(text), color = color, fontSize = 13.sp)
    }
}

@Composable
private fun Keypad(enabled: Boolean, keySize: Dp, onKey: (Char) -> Unit, modifier: Modifier = Modifier) {
    val rows = listOf("123", "456", "789", " 0<")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(keySize / 6)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(keySize * 0.39f)) {
                row.forEach { key ->
                    val shape = CircleShape
                    val base = Modifier.size(keySize).clip(shape)
                    when (key) {
                        ' ' -> Spacer(Modifier.size(keySize))
                        '<' -> {
                            val label = stringResource(R.string.delete_digit)
                            Box(
                                base.clickable(enabled = enabled, role = Role.Button) { onKey(key) }.semantics { contentDescription = label },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(NotesIcons.Backspace, contentDescription = null, tint = if (enabled) PinText else PinMuted, modifier = Modifier.size(keySize * 0.39f))
                            }
                        }
                        else -> Box(
                            base.background(PinKey).clickable(enabled = enabled, role = Role.Button) { onKey(key) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(key.toString(), color = if (enabled) PinText else PinMuted, fontSize = (keySize.value * 0.39f).sp)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Returns a function that shows the phone's own lock check: Android's biometric prompt with the screen lock
 * allowed from Android 11, and the older confirm-credential screen before that.
 */
@Composable
internal fun rememberDeviceCredentialCheck(onVerified: () -> Unit, onNoScreenLock: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val verified by rememberUpdatedState(onVerified)
    val title = stringResource(R.string.verify_title)
    val subtitle = stringResource(R.string.verify_subtitle)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) verified()
    }
    return {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isDeviceSecure) {
            onNoScreenLock()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            showBiometricPrompt(context, title, subtitle) { verified() }
        } else {
            @Suppress("DEPRECATION")
            val intent = keyguard.createConfirmDeviceCredentialIntent(title, subtitle)
            if (intent == null) onNoScreenLock() else launcher.launch(intent)
        }
    }
}

@RequiresApi(Build.VERSION_CODES.R)
private fun showBiometricPrompt(context: Context, title: String, subtitle: String, onVerified: () -> Unit) {
    BiometricPrompt.Builder(context)
        .setTitle(title)
        .setSubtitle(subtitle)
        // Strong biometrics or the screen lock: weak ones don't open the Keystore key that holds the vault's copy.
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        .build()
        .authenticate(
            CancellationSignal(),
            context.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    onVerified()
                }
            },
        )
}
