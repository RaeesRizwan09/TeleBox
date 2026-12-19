package com.telebox.app.ui.auth

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.telebox.app.ui.theme.TeleBoxNumericStyles
import com.telebox.app.ui.theme.TeleBoxTheme
import com.telebox.app.ui.theme.YumaObsidianTheme
import kotlin.math.sin

enum class AuthEntryMode { QR, PHONE }

@Immutable
sealed interface TeleBoxAuthStep {
    data class ApiCredentials(
        val apiId: String = "",
        val apiHash: String = ""
    ) : TeleBoxAuthStep

    data class Entry(
        val mode: AuthEntryMode = AuthEntryMode.QR,
        val phoneNumber: String = "",
        val qrExpiresInSeconds: Int? = null,
        val isQrExpired: Boolean = false,
        val configuredApiIdPreview: String = ""
    ) : TeleBoxAuthStep

    data class OtpChallenge(
        val phoneNumber: String,
        val code: String = ""
    ) : TeleBoxAuthStep

    data class TwoFactorChallenge(
        val passwordHint: String?,
        val sessionFingerprint: String,
        val password: String = ""
    ) : TeleBoxAuthStep
}

@Immutable
data class TeleBoxAuthUiState(
    val step: TeleBoxAuthStep = TeleBoxAuthStep.Entry(),
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null
)

@Immutable
data class TeleBoxAuthActions(
    val onApiIdChange: (String) -> Unit,
    val onApiHashChange: (String) -> Unit,
    val onSaveApiCredentials: () -> Unit,
    val onEditApiCredentials: () -> Unit,
    val onSelectMode: (AuthEntryMode) -> Unit,
    val onPhoneChange: (String) -> Unit,
    val onSubmitPhone: () -> Unit,
    val onRefreshQr: () -> Unit,
    val onOtpChange: (String) -> Unit,
    val onSubmitOtp: () -> Unit,
    val onPasswordChange: (String) -> Unit,
    val onSubmitPassword: () -> Unit,
    val onBackToEntry: () -> Unit
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TeleBoxAuthScreen(
    state: TeleBoxAuthUiState,
    actions: TeleBoxAuthActions,
    modifier: Modifier = Modifier,
    qrCodeContent: @Composable () -> Unit
) {
    val canStepBack = state.step is TeleBoxAuthStep.OtpChallenge ||
        state.step is TeleBoxAuthStep.TwoFactorChallenge
    BackHandler(enabled = canStepBack, onBack = actions.onBackToEntry)

    // Hoisted out of AnimatedContent's non-composable transitionSpec lambda
    val authEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.widthIn(max = 440.dp)
        ) {
            // Brand handshake header
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Connect TeleBox",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Authorize your Telegram account to mount your private cloud vault.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Primary auth card
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    AnimatedContent(
                        targetState = state.step,
                        transitionSpec = {
                            fadeIn(authEffectsSpec) togetherWith fadeOut(authEffectsSpec)
                        },
                        contentKey = { step -> step::class },
                        label = "auth_step_transition"
                    ) { step ->
                        when (step) {
                            is TeleBoxAuthStep.ApiCredentials -> AuthApiCredentialsContent(
                                step = step,
                                isSubmitting = state.isSubmitting,
                                actions = actions
                            )

                            is TeleBoxAuthStep.Entry -> AuthEntryContent(
                                step = step,
                                isSubmitting = state.isSubmitting,
                                actions = actions,
                                qrCodeContent = qrCodeContent
                            )

                            is TeleBoxAuthStep.OtpChallenge -> AuthOtpContent(
                                step = step,
                                isSubmitting = state.isSubmitting,
                                actions = actions
                            )

                            is TeleBoxAuthStep.TwoFactorChallenge -> AuthTwoFactorContent(
                                step = step,
                                isSubmitting = state.isSubmitting,
                                actions = actions
                            )
                        }
                    }

                    AnimatedVisibility(visible = !state.errorMessage.isNullOrBlank()) {
                        Text(
                            text = state.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 14.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Zero-server MTProto trust banner
            ZeroServerTrustBanner(modifier = Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AuthApiCredentialsContent(
    step: TeleBoxAuthStep.ApiCredentials,
    isSubmitting: Boolean,
    actions: TeleBoxAuthActions
) {
    val uriHandler = LocalUriHandler.current
    var showHash by rememberSaveable { mutableStateOf(false) }

    val cleanId = step.apiId.trim()
    val cleanHash = step.apiHash.trim()
    val isValid = cleanId.toIntOrNull() != null && cleanHash.length >= 16

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Telegram API Credentials",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Enter your personal API ID and API Hash from my.telegram.org to initialize the local MTProto engine.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Direct shortcut to my.telegram.org
        Surface(
            onClick = { uriHandler.openUri("https://my.telegram.org") },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "Get keys at my.telegram.org",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = step.apiId,
            onValueChange = { input -> actions.onApiIdChange(input.filter(Char::isDigit)) },
            label = { Text("API ID") },
            placeholder = { Text("e.g., 12345678") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = step.apiHash,
            onValueChange = { input -> actions.onApiHashChange(input.trim()) },
            label = { Text("API Hash") },
            placeholder = { Text("32-character hex hash") },
            singleLine = true,
            visualTransformation = if (showHash) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showHash = !showHash }) {
                    Icon(
                        imageVector = if (showHash) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (showHash) "Hide API Hash" else "Show API Hash"
                    )
                }
            },
            textStyle = TeleBoxNumericStyles.transferThroughput,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(
                onDone = { if (isValid && !isSubmitting) actions.onSaveApiCredentials() }
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(18.dp))

        Button(
            onClick = actions.onSaveApiCredentials,
            enabled = !isSubmitting && isValid,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            if (isSubmitting) {
                LoadingIndicator(
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                Text("Save & Continue")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AuthEntryContent(
    step: TeleBoxAuthStep.Entry,
    isSubmitting: Boolean,
    actions: TeleBoxAuthActions,
    qrCodeContent: @Composable () -> Unit
) {
    val haptics = LocalHapticFeedback.current

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = step.mode == AuthEntryMode.QR,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    actions.onSelectMode(AuthEntryMode.QR)
                },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.QrCode2,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                label = { Text("QR Code") }
            )
            SegmentedButton(
                selected = step.mode == AuthEntryMode.PHONE,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    actions.onSelectMode(AuthEntryMode.PHONE)
                },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.PhoneAndroid,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                label = { Text("Phone Number") }
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        when (step.mode) {
            AuthEntryMode.QR -> {
                // Dedicated white quiet-zone frame ensures reliable scanning in Vault Slate dark mode
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.White,
                    shadowElevation = 2.dp,
                    modifier = Modifier.size(220.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp)
                    ) {
                        if (step.isQrExpired) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "QR expired",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color(0xFF171C22)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(onClick = actions.onRefreshQr) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Generate new")
                                }
                            }
                        } else {
                            qrCodeContent()
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Open Telegram → Settings → Devices → Link Desktop Device",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                step.qrExpiresInSeconds?.let { seconds ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Refreshes in ${seconds}s",
                        style = TeleBoxNumericStyles.transferThroughput,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            AuthEntryMode.PHONE -> {
                OutlinedTextField(
                    value = step.phoneNumber,
                    onValueChange = actions.onPhoneChange,
                    label = { Text("Phone number") },
                    placeholder = { Text("+92 300 1234567") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Phone,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { actions.onSubmitPhone() }),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = actions.onSubmitPhone,
                    enabled = !isSubmitting && step.phoneNumber.length >= 7,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    if (isSubmitting) {
                        LoadingIndicator(
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    } else {
                        Text("Send verification code")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        TextButton(onClick = actions.onEditApiCredentials) {
            Icon(
                imageVector = Icons.Outlined.Key,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.size(6.dp))
            val label = if (step.configuredApiIdPreview.isNotBlank()) {
                "API ID ${step.configuredApiIdPreview} • Edit"
            } else {
                "Configure API ID & Hash"
            }
            Text(text = label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AuthOtpContent(
    step: TeleBoxAuthStep.OtpChallenge,
    isSubmitting: Boolean,
    actions: TeleBoxAuthActions
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Verification Code",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Check your Telegram app for the login code sent to ${step.phoneNumber}.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(18.dp))

        OutlinedTextField(
            value = step.code,
            onValueChange = { input -> actions.onOtpChange(input.filter(Char::isDigit).take(6)) },
            label = { Text("5-digit Telegram code") },
            singleLine = true,
            textStyle = TeleBoxNumericStyles.selectionCounter,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { actions.onSubmitOtp() }),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = actions.onSubmitOtp,
            enabled = !isSubmitting && step.code.length >= 5,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            if (isSubmitting) {
                LoadingIndicator(
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                Text("Verify & Continue")
            }
        }

        TextButton(onClick = actions.onBackToEntry) {
            Text("Use a different method")
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AuthTwoFactorContent(
    step: TeleBoxAuthStep.TwoFactorChallenge,
    isSubmitting: Boolean,
    actions: TeleBoxAuthActions
) {
    var showPassword by rememberSaveable { mutableStateOf(false) }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Two-Step Verification",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Your Telegram account is protected by a cloud password.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Tap-to-reveal Yuma Spoiler Veil for sensitive 2FA hint & local MTProto session key
        YumaSpoilerVeil(
            hiddenLabel = "Tap to reveal 2FA hint & session key",
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!step.passwordHint.isNullOrBlank()) {
                    Text(
                        text = "Hint: ${step.passwordHint}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = "MTProto Key: ${step.sessionFingerprint}",
                    style = TeleBoxNumericStyles.transferThroughput,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = step.password,
            onValueChange = actions.onPasswordChange,
            label = { Text("Cloud password") },
            singleLine = true,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (showPassword) "Hide password" else "Show password"
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { actions.onSubmitPassword() }),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = actions.onSubmitPassword,
            enabled = !isSubmitting && step.password.isNotEmpty(),
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            if (isSubmitting) {
                LoadingIndicator(
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                Text("Unlock Vault")
            }
        }

        TextButton(onClick = actions.onBackToEntry) {
            Text("Cancel sign-in")
        }
    }
}

/**
 * Reusable Yuma Obsidian tap-to-reveal spoiler veil for sensitive 2FA hints,
 * session fingerprints, or recovery keys.
 *
 * - Android 12+ (API 31+): Hardware blur + animated particle shimmer.
 * - Android 8-11 (API 26-30): Opaque obsidian scrim + particle shimmer (keeps data strictly hidden).
 */
@Composable
fun YumaSpoilerVeil(
    hiddenLabel: String,
    modifier: Modifier = Modifier,
    initiallyRevealed: Boolean = false,
    content: @Composable () -> Unit
) {
    YumaObsidianTheme {
        val haptics = LocalHapticFeedback.current
        var revealed by rememberSaveable { mutableStateOf(initiallyRevealed) }
        val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

        val shimmerTransition = rememberInfiniteTransition(label = "yuma_spoiler_shimmer")
        val phase by shimmerTransition.animateFloat(
            initialValue = 0f,
            targetValue = 6.283185f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "particle_phase"
        )

        // Deterministic lightweight sparkle positions (normalized 0f..1f)
        val particles = remember {
            List(28) { idx ->
                val x = ((idx * 37 + 13) % 97) / 97f
                val y = ((idx * 53 + 7) % 89) / 89f
                val offset = (idx % 7) * 0.9f
                Triple(x, y, offset)
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = modifier
                .clip(RoundedCornerShape(16.dp))
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    revealed = !revealed
                }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                // Underlying sensitive content
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (!revealed && supportsBlur) Modifier.blur(14.dp) else Modifier
                        )
                ) {
                    if (revealed || supportsBlur) {
                        content()
                    } else {
                        // On API 26-30 do not draw sensitive text unblurred underneath
                        Spacer(modifier = Modifier.height(34.dp))
                    }
                }

                // Animated Yuma particle veil when hidden
                AnimatedVisibility(
                    visible = !revealed,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.matchParentSize()
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                if (supportsBlur) Color(0xB305070A)
                                else TeleBoxTheme.extendedColors.yumaLegacyScrimFallback
                            )
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            particles.forEach { (nx, ny, offset) ->
                                val twinkle = ((sin(phase + offset) + 1f) * 0.5f).coerceIn(0.15f, 0.85f)
                                drawCircle(
                                    color = Color.White.copy(alpha = twinkle * 0.55f),
                                    radius = 1.6.dp.toPx(),
                                    center = Offset(size.width * nx, size.height * ny)
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Visibility,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = hiddenLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZeroServerTrustBanner(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.VerifiedUser,
                contentDescription = null,
                tint = TeleBoxTheme.extendedColors.cachedOfflineBadge,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "Direct MTProto via local Rust engine. Your session and credentials never touch a third-party server.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
