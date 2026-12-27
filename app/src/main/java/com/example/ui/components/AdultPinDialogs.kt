package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.local.AdultPinLock
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinemaRedDark
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SoraFontFamily
import com.example.ui.theme.TextSecondary

@Composable
fun AdultPinUnlockDialog(
    onUnlocked: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var pinInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    val cardShape = RoundedCornerShape(24.dp)
    val ctaShape = RoundedCornerShape(14.dp)

    fun attemptUnlock() {
        when {
            pinInput.length < 4 -> errorText = "Enter a 4-digit PIN."
            AdultPinLock.verifyPin(context, pinInput) -> {
                AdultPinLock.markUnlockedThisSession()
                onUnlocked()
            }
            else -> {
                errorText = "Wrong PIN. Please try again."
                pinInput = ""
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(16.dp, cardShape, spotColor = Color.Black)
                .clip(cardShape)
                .background(
                    Brush.verticalGradient(
                        listOf(ObsidianCard, ObsidianSurface, ObsidianBackground)
                    )
                )
                .border(1.dp, GlassHairline, cardShape)
                .padding(22.dp)
                .testTag("adult_pin_unlock_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CinemaRed, CinemaRedDark)))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "18+ PIN Lock",
                        tint = PureWhite,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Enter 18+ PIN",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = SoraFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    ),
                    color = PureWhite
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Enter your 4-digit PIN to open the 18+ category.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(4)
                        pinInput = digits
                        errorText = null
                        if (digits.length == 4 && AdultPinLock.verifyPin(context, digits)) {
                            AdultPinLock.markUnlockedThisSession()
                            onUnlocked()
                        }
                    },
                    singleLine = true,
                    placeholder = { Text("••••", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { attemptUnlock() }),
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = SoraFontFamily,
                        textAlign = TextAlign.Center,
                        letterSpacing = 8.sp,
                        color = PureWhite
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CinemaRed,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.20f),
                        focusedContainerColor = ObsidianBackground,
                        unfocusedContainerColor = ObsidianBackground,
                        cursorColor = CinemaRed
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adult_pin_unlock_input")
                )

                if (!errorText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = ErrorRed
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(ctaShape)
                        .background(Brush.horizontalGradient(listOf(CinemaRed, CinemaRedDark)))
                        .tvFocusHighlight(ctaShape, PureWhite)
                        .clickable { attemptUnlock() }
                        .testTag("adult_pin_unlock_submit"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = PureWhite, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Unlock",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = SoraFontFamily, fontWeight = FontWeight.Bold),
                            color = PureWhite
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = onDismiss,
                    shape = ctaShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .tvFocusHighlight(ctaShape, PureWhite)
                ) {
                    Text("Cancel", color = TextSecondary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun AdultPinManageDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val hasExistingPin = remember { AdultPinLock.isPinSet(context) }
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    val cardShape = RoundedCornerShape(24.dp)
    val ctaShape = RoundedCornerShape(14.dp)

    fun attemptSave() {
        if (hasExistingPin && !AdultPinLock.verifyPin(context, currentPin)) {
            errorText = "Current PIN is incorrect."
            return
        }
        if (newPin.length != 4) {
            errorText = "Enter a 4-digit PIN."
            return
        }
        if (confirmPin.length != 4) {
            errorText = "Confirm your 4-digit PIN."
            return
        }
        if (newPin != confirmPin) {
            errorText = "PINs do not match. Please re-enter."
            confirmPin = ""
            return
        }
        AdultPinLock.setPin(context, newPin)
        onDismiss()
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(16.dp, cardShape, spotColor = Color.Black)
                .clip(cardShape)
                .background(
                    Brush.verticalGradient(
                        listOf(ObsidianCard, ObsidianSurface, ObsidianBackground)
                    )
                )
                .border(1.dp, GlassHairline, cardShape)
                .padding(22.dp)
                .testTag("adult_pin_manage_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CinemaRed, CinemaRedDark)))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Manage 18+ PIN",
                        tint = PureWhite,
                        modifier = Modifier.size(25.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = if (hasExistingPin) "Manage 18+ PIN" else "Set 18+ PIN",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = SoraFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    ),
                    color = PureWhite
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (hasExistingPin) {
                        "Enter current PIN to change or turn off the lock."
                    } else {
                        "Set a 4-digit PIN to lock the 18+ tab."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CinemaRed,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.20f),
                    focusedTextColor = PureWhite,
                    unfocusedTextColor = PureWhite,
                    focusedLabelColor = PureWhite,
                    unfocusedLabelColor = TextSecondary,
                    focusedContainerColor = ObsidianBackground,
                    unfocusedContainerColor = ObsidianBackground,
                    cursorColor = CinemaRed
                )

                if (hasExistingPin) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = {
                            currentPin = it.filter { c -> c.isDigit() }.take(4)
                            errorText = null
                        },
                        singleLine = true,
                        label = { Text("Current 4-digit PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                            imeAction = ImeAction.Next
                        ),
                        colors = fieldColors,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                }

                OutlinedTextField(
                    value = newPin,
                    onValueChange = {
                        newPin = it.filter { c -> c.isDigit() }.take(4)
                        errorText = null
                    },
                    singleLine = true,
                    label = { Text(if (hasExistingPin) "New 4-digit PIN" else "4-digit PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Next
                    ),
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = {
                        confirmPin = it.filter { c -> c.isDigit() }.take(4)
                        errorText = null
                    },
                    singleLine = true,
                    label = { Text(if (hasExistingPin) "Confirm new 4-digit PIN" else "Confirm 4-digit PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { attemptSave() }),
                    colors = fieldColors,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adult_pin_confirm_input")
                )

                if (!errorText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = ErrorRed
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(ctaShape)
                        .background(Brush.horizontalGradient(listOf(CinemaRed, CinemaRedDark)))
                        .tvFocusHighlight(ctaShape, PureWhite)
                        .clickable { attemptSave() }
                        .testTag("adult_pin_save_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (hasExistingPin) "Update PIN" else "Enable PIN Lock",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = SoraFontFamily, fontWeight = FontWeight.Bold),
                        color = PureWhite
                    )
                }

                if (hasExistingPin) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = {
                                if (!AdultPinLock.verifyPin(context, currentPin)) {
                                    errorText = "Enter current PIN to remove lock."
                                } else {
                                    AdultPinLock.clearPin(context)
                                    onDismiss()
                                }
                            },
                            shape = ctaShape,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .tvFocusHighlight(ctaShape, PureWhite)
                        ) {
                            Text("Remove PIN", color = ErrorRed, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            onClick = onDismiss,
                            shape = ctaShape,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .tvFocusHighlight(ctaShape, PureWhite)
                        ) {
                            Text("Cancel", color = TextSecondary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(
                        onClick = onDismiss,
                        shape = ctaShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .tvFocusHighlight(ctaShape, PureWhite)
                    ) {
                        Text("Cancel", color = TextSecondary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
