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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.local.AdultPinLock
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SoraFontFamily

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

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(20.dp, cardShape, spotColor = CinemaRed.copy(alpha = 0.5f))
                .clip(cardShape)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF18284B), Color(0xFF0E172E), Color(0xFF0A1121))
                    )
                )
                .border(
                    1.dp,
                    Brush.linearGradient(
                        listOf(ElectricCyan.copy(alpha = 0.55f), Color.White.copy(alpha = 0.16f), CinemaRed.copy(alpha = 0.45f))
                    ),
                    cardShape
                )
                .padding(22.dp)
                .testTag("adult_pin_unlock_dialog")
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CinemaRed, ElectricCyan)))
                        .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape),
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
                    color = Color(0xFFB4C2DA),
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
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    textStyle = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = SoraFontFamily,
                        textAlign = TextAlign.Center,
                        letterSpacing = 8.sp,
                        color = PureWhite
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                        focusedContainerColor = Color(0xFF0A1224),
                        unfocusedContainerColor = Color(0xFF0A1224),
                        cursorColor = ElectricCyan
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
                        .background(Brush.horizontalGradient(listOf(CinemaRed, ElectricCyan)))
                        .clickable {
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Cancel", color = Color(0xFFAAB8D0), fontWeight = FontWeight.SemiBold)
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
    var errorText by remember { mutableStateOf<String?>(null) }

    val cardShape = RoundedCornerShape(24.dp)
    val ctaShape = RoundedCornerShape(14.dp)

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(20.dp, cardShape, spotColor = CinemaRed.copy(alpha = 0.5f))
                .clip(cardShape)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF18284B), Color(0xFF0E172E), Color(0xFF0A1121))
                    )
                )
                .border(
                    1.dp,
                    Brush.linearGradient(
                        listOf(ElectricCyan.copy(alpha = 0.55f), Color.White.copy(alpha = 0.16f), CinemaRed.copy(alpha = 0.45f))
                    ),
                    cardShape
                )
                .padding(22.dp)
                .testTag("adult_pin_manage_dialog")
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CinemaRed, ElectricCyan)))
                        .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape),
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
                    color = Color(0xFFB4C2DA),
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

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
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                            focusedTextColor = PureWhite,
                            unfocusedTextColor = PureWhite,
                            focusedLabelColor = ElectricCyan,
                            unfocusedLabelColor = Color(0xFF9EB0CC),
                            focusedContainerColor = Color(0xFF0A1224),
                            unfocusedContainerColor = Color(0xFF0A1224)
                        ),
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
                    label = { Text(if (hasExistingPin) "New 4-digit PIN (optional)" else "4-digit PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                        focusedTextColor = PureWhite,
                        unfocusedTextColor = PureWhite,
                        focusedLabelColor = ElectricCyan,
                        unfocusedLabelColor = Color(0xFF9EB0CC),
                        focusedContainerColor = Color(0xFF0A1224),
                        unfocusedContainerColor = Color(0xFF0A1224)
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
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
                        .background(Brush.horizontalGradient(listOf(CinemaRed, ElectricCyan)))
                        .clickable {
                            if (hasExistingPin && !AdultPinLock.verifyPin(context, currentPin)) {
                                errorText = "Current PIN is incorrect."
                                return@clickable
                            }
                            if (newPin.length != 4) {
                                errorText = "Enter a 4-digit PIN."
                                return@clickable
                            }
                            AdultPinLock.setPin(context, newPin)
                            onDismiss()
                        }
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
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Remove PIN", color = ErrorRed, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Cancel", color = Color(0xFFAAB8D0), fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("Cancel", color = Color(0xFFAAB8D0), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
