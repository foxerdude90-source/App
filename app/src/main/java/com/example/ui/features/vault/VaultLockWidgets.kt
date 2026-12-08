package com.example.ui.features.vault

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.vault.VaultCryptoEngine
import com.example.core.vault.VaultLockFormat
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperAmberSoft
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite
import kotlin.math.hypot

/**
 * Interactive 3x3 Android Pattern Lock Canvas with automatic intermediate dot snapping
 * (e.g., dragging 0 -> 2 automatically connects dot 1) and haptic feedback per dot.
 */
@Composable
fun VaultPatternLockCanvas(
    selectedDots: List<Int>,
    isError: Boolean,
    onPatternChanged: (List<Int>) -> Unit,
    onPatternCompleted: (List<Int>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var liveFingerPos by remember { mutableStateOf<Offset?>(null) }

    Box(
        modifier = modifier
            .widthIn(max = 264.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(18.dp))
            .background(StudioSnow)
            .testTag("vault_pattern_canvas")
            .pointerInput(Unit) {
                val hitRadiusPx = 30.dp.toPx()
                fun dotCenter(index: Int): Offset {
                    val row = index / 3
                    val col = index % 3
                    val pad = size.width * 0.17f
                    val step = (size.width - pad * 2f) / 2f
                    return Offset(pad + col * step, pad + row * step)
                }

                fun hitDot(pos: Offset): Int? {
                    for (i in 0..8) {
                        val c = dotCenter(i)
                        if (hypot(pos.x - c.x, pos.y - c.y) <= hitRadiusPx) return i
                    }
                    return null
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val active = mutableListOf<Int>()
                    hitDot(down.position)?.let { first ->
                        active.add(first)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    liveFingerPos = down.position
                    onPatternChanged(active.toList())

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                            ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                        liveFingerPos = change.position
                        val hit = hitDot(change.position)
                        if (hit != null && hit !in active) {
                            val prev = active.lastOrNull()
                            if (prev != null) {
                                val mid = VaultCryptoEngine.intermediatePatternDot(prev, hit)
                                if (mid != null && mid !in active) {
                                    active.add(mid)
                                }
                            }
                            active.add(hit)
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPatternChanged(active.toList())
                        }
                    }
                    liveFingerPos = null
                    if (active.isNotEmpty()) {
                        onPatternCompleted(active.toList())
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pad = size.width * 0.17f
            val step = (size.width - pad * 2f) / 2f
            fun centerOf(idx: Int): Offset = Offset(pad + (idx % 3) * step, pad + (idx / 3) * step)

            val activeColor = if (isError) ClipperRose else ClipperIndigo
            val pathColor = activeColor.copy(alpha = 0.72f)

            // Draw connecting segments between selected dots
            for (i in 0 until selectedDots.lastIndex) {
                drawLine(
                    color = pathColor,
                    start = centerOf(selectedDots[i]),
                    end = centerOf(selectedDots[i + 1]),
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            // Trailing line to active finger position
            val lastDot = selectedDots.lastOrNull()
            val finger = liveFingerPos
            if (lastDot != null && finger != null) {
                drawLine(
                    color = activeColor.copy(alpha = 0.42f),
                    start = centerOf(lastDot),
                    end = finger,
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            // Draw the 9 grid nodes
            for (i in 0..8) {
                val c = centerOf(i)
                val isSelected = i in selectedDots
                if (isSelected) {
                    drawCircle(
                        color = activeColor.copy(alpha = 0.18f),
                        radius = 22.dp.toPx(),
                        center = c,
                    )
                    drawCircle(
                        color = StudioWhite,
                        radius = 12.dp.toPx(),
                        center = c,
                    )
                    drawCircle(
                        color = activeColor,
                        radius = 12.dp.toPx(),
                        center = c,
                        style = Stroke(width = 2.6.dp.toPx(), join = StrokeJoin.Round),
                    )
                    drawCircle(
                        color = activeColor,
                        radius = 5.dp.toPx(),
                        center = c,
                    )
                } else {
                    drawCircle(
                        color = StudioBorder,
                        radius = 11.dp.toPx(),
                        center = c,
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                    drawCircle(
                        color = InkMuted,
                        radius = 4.dp.toPx(),
                        center = c,
                    )
                }
            }
        }
    }
}

/**
 * Tactile 4-to-8 digit Numeric PIN keypad with masked dot indicators and 48dp+ touch targets.
 */
@Composable
fun VaultNumericPinPad(
    pin: String,
    label: String,
    isError: Boolean,
    submitLabel: String,
    onPinChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val rows = remember {
        listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (isError) ClipperRose else InkSlate,
        )

        // Masked PIN Dots Indicator (4..8 digits)
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 4.dp),
        ) {
            val dotCount = maxOf(4, pin.length.coerceAtMost(8))
            repeat(dotCount) { idx ->
                val filled = idx < pin.length
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                filled && isError -> ClipperRose
                                filled -> ClipperIndigo
                                else -> StudioBorder
                            },
                        ),
                )
            }
        }

        // 3x4 Numeric Keypad
        Column(
            modifier = Modifier.widthIn(max = 276.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { digit ->
                        PinKeyButton(
                            onClick = {
                                if (pin.length < 8) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onPinChange(pin + digit)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_pin_key_$digit"),
                        ) {
                            Text(
                                text = digit,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = InkObsidian,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PinKeyButton(
                    onClick = { onPinChange("") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vault_pin_key_clear"),
                ) {
                    Icon(Icons.Filled.Clear, contentDescription = "Clear PIN", tint = InkSlate)
                }
                PinKeyButton(
                    onClick = {
                        if (pin.length < 8) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPinChange(pin + "0")
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vault_pin_key_0"),
                ) {
                    Text(
                        text = "0",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = InkObsidian,
                    )
                }
                PinKeyButton(
                    onClick = {
                        if (pin.isNotEmpty()) onPinChange(pin.dropLast(1))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vault_pin_key_backspace"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Delete digit", tint = InkSlate)
                }
            }
        }

        Button(
            onClick = onSubmit,
            enabled = pin.length >= 4,
            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("vault_submit_passphrase_button"),
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(submitLabel)
        }
    }
}

@Composable
private fun PinKeyButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = StudioSnow,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = modifier.height(52.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
fun VaultLockFormatSelector(
    selected: VaultLockFormat,
    onSelect: (VaultLockFormat) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        VaultLockFormat.entries.forEach { fmt ->
            val icon = when (fmt) {
                VaultLockFormat.PIN_NUMERIC -> Icons.Filled.Pin
                VaultLockFormat.PATTERN_3X3 -> Icons.Filled.GridOn
                VaultLockFormat.PASSWORD -> Icons.Filled.Password
            }
            FilterChip(
                selected = selected == fmt,
                onClick = { onSelect(fmt) },
                leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(fmt.label) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("vault_format_${fmt.name.lowercase()}"),
            )
        }
    }
}

/**
 * Security & Decoy Vault Settings Panel (only visible when authenticated into the REAL vault,
 * completely hidden in Decoy Space so an intruder using the Fake PIN never suspects a hidden vault).
 */
@Composable
fun VaultSecuritySettingsCard(
    currentFormat: VaultLockFormat,
    hasDecoyLock: Boolean,
    isBusy: Boolean,
    onSaveDecoySecret: (String) -> Unit,
    onRemoveDecoy: () -> Unit,
    onChangeRealLock: (VaultLockFormat, String) -> Unit,
    onClose: () -> Unit,
) {
    var decoyInput by remember { mutableStateOf("") }
    var decoyPatternDots by remember { mutableStateOf<List<Int>>(emptyList()) }

    var newFormat by remember { mutableStateOf(currentFormat) }
    var newRealSecret by remember { mutableStateOf("") }
    var newRealPatternDots by remember { mutableStateOf<List<Int>>(emptyList()) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vault_security_settings_card"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Shield, contentDescription = null, tint = ClipperIndigo)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Lock Format & Fake (Decoy) Vault",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                    Text(
                        text = "Active format: ${currentFormat.label} • Fake Decoy: ${if (hasDecoyLock) "Enabled" else "Off"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSlate,
                    )
                }
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = ClipperIndigo,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onClose() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            // Section A: Fake / Decoy Lock Setup
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ClipperAmberSoft,
                border = BorderStroke(0.75.dp, ClipperAmber.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Fake / Decoy ${currentFormat.label} (Plausible Deniability)",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                    Text(
                        text = "Entering your Fake ${currentFormat.label} opens a separate, clean decoy vault while keeping your real encrypted photos, videos & files 100% locked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )

                    if (currentFormat == VaultLockFormat.PATTERN_3X3) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            VaultPatternLockCanvas(
                                selectedDots = decoyPatternDots,
                                isError = false,
                                onPatternChanged = { decoyPatternDots = it },
                                onPatternCompleted = { dots ->
                                    if (dots.size >= 4) {
                                        decoyInput = VaultCryptoEngine.encodePatternSecret(dots)
                                    }
                                },
                                modifier = Modifier.widthIn(max = 210.dp),
                            )
                        }
                        Text(
                            text = if (decoyPatternDots.size >= 4) "Decoy pattern ready (${decoyPatternDots.size} dots)" else "Draw a different 4+ dot decoy pattern",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSlate,
                        )
                    } else {
                        OutlinedTextField(
                            value = decoyInput,
                            onValueChange = { raw ->
                                decoyInput = if (currentFormat == VaultLockFormat.PIN_NUMERIC) {
                                    raw.filter { it.isDigit() }.take(8)
                                } else {
                                    raw
                                }
                            },
                            label = { Text("Set Fake ${currentFormat.label}") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("vault_decoy_secret_input"),
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onSaveDecoySecret(decoyInput)
                                decoyInput = ""
                                decoyPatternDots = emptyList()
                            },
                            enabled = !isBusy && decoyInput.length >= 4,
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_save_decoy_button"),
                        ) {
                            Text(if (hasDecoyLock) "Update Fake Lock" else "Enable Fake Lock")
                        }
                        if (hasDecoyLock) {
                            OutlinedButton(
                                onClick = onRemoveDecoy,
                                enabled = !isBusy,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("vault_remove_decoy_button"),
                            ) {
                                Text("Disable", color = ClipperRose)
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = StudioBorder)

            // Section B: Switch Real Lock Format (PIN / Pattern / Password)
            Text(
                text = "Change Vault Lock Format or Credential",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = InkObsidian,
            )
            VaultLockFormatSelector(
                selected = newFormat,
                onSelect = {
                    newFormat = it
                    newRealSecret = ""
                    newRealPatternDots = emptyList()
                },
            )

            if (newFormat == VaultLockFormat.PATTERN_3X3) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    VaultPatternLockCanvas(
                        selectedDots = newRealPatternDots,
                        isError = false,
                        onPatternChanged = { newRealPatternDots = it },
                        onPatternCompleted = { dots ->
                            if (dots.size >= 4) {
                                newRealSecret = VaultCryptoEngine.encodePatternSecret(dots)
                            }
                        },
                        modifier = Modifier.widthIn(max = 210.dp),
                    )
                }
            } else {
                OutlinedTextField(
                    value = newRealSecret,
                    onValueChange = { raw ->
                        newRealSecret = if (newFormat == VaultLockFormat.PIN_NUMERIC) {
                            raw.filter { it.isDigit() }.take(8)
                        } else {
                            raw
                        }
                    },
                    label = { Text("New Real ${newFormat.label}") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Button(
                onClick = {
                    onChangeRealLock(newFormat, newRealSecret)
                    newRealSecret = ""
                    newRealPatternDots = emptyList()
                },
                enabled = !isBusy && newRealSecret.length >= 4,
                colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vault_rekey_button"),
            ) {
                Text("Re-Encrypt Vault with New ${newFormat.label}")
            }
        }
    }
}
