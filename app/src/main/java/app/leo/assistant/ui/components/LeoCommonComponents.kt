package app.leo.assistant.ui.components

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.leo.assistant.assistant.session.MessageKind
import app.leo.assistant.assistant.session.MessageSender
import app.leo.assistant.assistant.session.SessionMessage
import app.leo.assistant.core.command.ClarificationRequest
import app.leo.assistant.core.command.CommandAction
import app.leo.assistant.permissions.PermissionType
import app.leo.assistant.storage.AnimationIntensity
import app.leo.assistant.storage.ListeningAnimStyle
import app.leo.assistant.storage.SpeakingAnimStyle
import app.leo.assistant.ui.theme.LocalLeoMetrics
import kotlin.math.PI
import kotlin.math.sin

object LeoClassicPalette {
    val Blue = Color(0xFF2563EB)
    val Red = Color(0xFF0EA5E9)
    val Yellow = Color(0xFFF59E0B)
    val Green = Color(0xFF10B981)
    val FourDots = listOf(Blue, Red, Yellow, Green)
}

object LeoFeedbackHelper {
    fun performHaptic(context: Context, enabled: Boolean, heavy: Boolean = false) {
        if (!enabled) return
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return

        if (!vibrator.hasVibrator()) return
        val effect = if (heavy) {
            VibrationEffect.createOneShot(26L, VibrationEffect.DEFAULT_AMPLITUDE)
        } else {
            VibrationEffect.createOneShot(12L, 100)
        }
        vibrator.vibrate(effect)
    }

    fun playCue(enabled: Boolean, toneType: Int = ToneGenerator.TONE_PROP_BEEP) {
        if (!enabled) return
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 30)
            tg.startTone(toneType, 65)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching { tg.release() }
            }, 120L)
        }
    }
}

@Composable
fun LeoBrandMark(
    size: Dp = 28.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        // Original copyrighted-free Leo crest: Cobalt shield + crisp L monogram + Amber spark
        drawCircle(color = Color(0xFF1E40AF), radius = w * 0.48f, center = Offset(w * 0.5f, h * 0.5f))
        val stroke = (w * 0.13f).coerceAtLeast(2.dp.toPx())
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.29f, h * 0.25f),
            size = Size(stroke, h * 0.48f),
            cornerRadius = CornerRadius(stroke / 2f, stroke / 2f)
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.29f, h * 0.62f),
            size = Size(w * 0.44f, stroke),
            cornerRadius = CornerRadius(stroke / 2f, stroke / 2f)
        )
        drawCircle(color = Color(0xFF38BDF8), radius = w * 0.085f, center = Offset(w * 0.64f, h * 0.44f))
        drawCircle(color = Color(0xFFFBBF24), radius = w * 0.10f, center = Offset(w * 0.69f, h * 0.29f))
    }
}

@Composable
fun LeoClassicHorizonBar(
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val metrics = LocalLeoMetrics.current
    val animate = !metrics.reducedMotion && metrics.animationIntensity != AnimationIntensity.OFF
    val shimmer = if (animate && active) {
        val transition = rememberInfiniteTransition(label = "leo_horizon_glow")
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "glow"
        )
        p
    } else 0.5f

    val alpha = if (active) (0.78f + 0.22f * shimmer) else 0.82f
    val gradient = Brush.horizontalGradient(
        colors = listOf(
            LeoClassicPalette.Blue.copy(alpha = alpha),
            LeoClassicPalette.Red.copy(alpha = alpha),
            LeoClassicPalette.Yellow.copy(alpha = alpha),
            LeoClassicPalette.Green.copy(alpha = alpha)
        )
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(if (active) 4.dp else 3.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(gradient)
    )
}

@Composable
fun LeoListeningIndicator(
    isListening: Boolean,
    isSpeaking: Boolean,
    audioLevel: Float,
    listeningStyle: ListeningAnimStyle,
    speakingStyle: SpeakingAnimStyle,
    modifier: Modifier = Modifier
) {
    val metrics = LocalLeoMetrics.current
    val primary = MaterialTheme.colorScheme.primary
    val animate = !metrics.reducedMotion && metrics.animationIntensity != AnimationIntensity.OFF

    val phase = if (animate && (isListening || isSpeaking)) {
        val transition = rememberInfiniteTransition(label = "leo_classic_wave")
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (metrics.animationIntensity == AnimationIntensity.SUBTLE) 1200 else 780,
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "phase"
        )
        p
    } else {
        0f
    }

    val clampedLevel = audioLevel.coerceIn(0.10f, 1f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(30.dp)
    ) {
        val w = this.size.width
        val h = this.size.height
        val cy = h / 2f

        if (isListening && listeningStyle == ListeningAnimStyle.MINIMAL_LINE) {
            val span = w * (0.28f + 0.56f * clampedLevel)
            drawLine(
                color = LeoClassicPalette.Blue,
                start = Offset((w - span) / 2f, cy),
                end = Offset((w + span) / 2f, cy),
                strokeWidth = 3.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            return@Canvas
        }

        if (isListening && listeningStyle == ListeningAnimStyle.PULSE_RING) {
            val baseR = h * 0.28f
            val extra = h * 0.18f * clampedLevel * (0.65f + 0.35f * sin(phase))
            drawCircle(color = primary.copy(alpha = 0.22f), radius = baseR + extra, center = Offset(w / 2f, cy))
            drawCircle(color = primary, radius = baseR * 0.72f, center = Offset(w / 2f, cy))
            return@Canvas
        }

        // Classic 4-dot / 4-bar Google Assistant cadence
        val colors = LeoClassicPalette.FourDots
        val count = colors.size
        val spacing = 14.dp.toPx()
        val dotW = 7.dp.toPx()
        val startX = (w - (count - 1) * spacing) / 2f

        for (i in 0 until count) {
            val wave = if (isListening || isSpeaking) {
                val amp = if (isListening) clampedLevel else 0.75f
                ((sin(phase + i * 0.95f) + 1f) / 2f) * amp
            } else {
                0f
            }

            if (isListening || (isSpeaking && speakingStyle == SpeakingAnimStyle.BAR_EQUALIZER)) {
                val barH = (dotW + h * 0.65f * wave).coerceIn(dotW, h * 0.88f)
                drawRoundRect(
                    color = colors[i],
                    topLeft = Offset(startX + i * spacing - dotW / 2f, cy - barH / 2f),
                    size = Size(dotW, barH),
                    cornerRadius = CornerRadius(dotW / 2f, dotW / 2f)
                )
            } else {
                val offsetY = if (isSpeaking && speakingStyle == SpeakingAnimStyle.WAVE_DOTS) {
                    (sin(phase + i * 0.95f) * 5.dp.toPx())
                } else 0f
                drawCircle(
                    color = colors[i].copy(alpha = if (isListening || isSpeaking) 1f else 0.72f),
                    radius = dotW / 2f,
                    center = Offset(startX + i * spacing, cy + offsetY)
                )
            }
        }
    }
}

@Composable
fun LeoMicControl(
    isListening: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp
) {
    val surfaceBg = MaterialTheme.colorScheme.surface
    val borderCol = if (isListening) LeoClassicPalette.Blue.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline
    Surface(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(if (isListening) 2.dp else 1.dp, borderCol, CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = if (isListening) LeoClassicPalette.Blue.copy(alpha = 0.12f) else surfaceBg,
        shadowElevation = if (isListening) 6.dp else 3.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isListening) {
                Canvas(modifier = Modifier.size(size * 0.55f)) {
                    val w = this.size.width
                    val h = this.size.height
                    val barW = 3.5.dp.toPx()
                    val step = w / 4f
                    val heights = listOf(0.45f, 0.82f, 0.58f, 0.72f)
                    LeoClassicPalette.FourDots.forEachIndexed { idx, col ->
                        val bh = h * heights[idx]
                        drawRoundRect(
                            color = col,
                            topLeft = Offset(step * idx + (step - barW) / 2f, (h - bh) / 2f),
                            size = Size(barW, bh),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                        )
                    }
                }
            } else {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = "Speak",
                    tint = LeoClassicPalette.Blue,
                    modifier = Modifier.size(size * 0.46f)
                )
            }
        }
    }
}

/** Shared Classic Google Assistant bottom dock: Keyboard | 4-color Wave / Mic | Search Screen or Lens + 4-color light bar. */
@Composable
fun GoogleAssistantBottomDock(
    isListening: Boolean,
    isSpeaking: Boolean,
    audioLevel: Float,
    listeningStyle: ListeningAnimStyle,
    speakingStyle: SpeakingAnimStyle,
    showKeyboardActive: Boolean,
    onToggleKeyboard: () -> Unit,
    onMicClick: () -> Unit,
    onOpenLens: () -> Unit,
    useSearchScreenAction: Boolean = false,
    onSearchScreen: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onToggleKeyboard) {
                Icon(
                    imageVector = Icons.Rounded.Keyboard,
                    contentDescription = "Type",
                    tint = if (showKeyboardActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isListening || isSpeaking) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(onClick = onMicClick)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    LeoListeningIndicator(
                        isListening = isListening,
                        isSpeaking = isSpeaking,
                        audioLevel = audioLevel,
                        listeningStyle = listeningStyle,
                        speakingStyle = speakingStyle
                    )
                }
            } else {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    LeoMicControl(
                        isListening = false,
                        onClick = onMicClick,
                        size = 50.dp
                    )
                }
            }

            IconButton(onClick = if (useSearchScreenAction) onSearchScreen else onOpenLens) {
                Icon(
                    imageVector = if (useSearchScreenAction) Icons.Rounded.Screenshot else Icons.Rounded.CenterFocusStrong,
                    contentDescription = if (useSearchScreenAction) "Search screen" else "Lens",
                    tint = if (useSearchScreenAction) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        LeoClassicHorizonBar(
            active = isListening || isSpeaking,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
    }
}

/** Shared Classic Google Assistant conversation bubble/card item. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClassicAssistantMessageRow(
    msg: SessionMessage,
    onClarificationReply: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onActionClick: (Long, CommandAction) -> Unit,
    onRequestPermissions: (List<PermissionType>, String?) -> Unit,
    onUserInteraction: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var manualClarify by remember(msg.id) { mutableStateOf("") }
    val isUser = msg.sender == MessageSender.USER

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        if (isUser) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.widthIn(max = 285.dp)
            ) {
                Text(
                    text = msg.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        } else {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .widthIn(max = 335.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        LeoBrandMark(size = 18.dp, modifier = Modifier.padding(top = 3.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (msg.kind == MessageKind.ERROR) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )

                            if (msg.hasPendingConfirmation) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = onConfirm) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Confirm")
                                    }
                                    OutlinedButton(onClick = onCancel) { Text("Cancel") }
                                }
                            }

                            if (msg.missingPermissions.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                FilledTonalButton(
                                    onClick = { onRequestPermissions(msg.missingPermissions, msg.retryInput) }
                                ) {
                                    Text("Allow ${msg.missingPermissions.joinToString(" & ") { it.title }}")
                                }
                            }

                            msg.clarification?.let { clar ->
                                Spacer(modifier = Modifier.height(10.dp))
                                when (clar) {
                                    is ClarificationRequest.PickOption -> {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            clar.options.forEach { opt ->
                                                FilledTonalButton(onClick = { onClarificationReply(opt.value) }) {
                                                    val label = if (opt.detail.isNotBlank()) "${opt.label} (${opt.detail})" else opt.label
                                                    Text(label)
                                                }
                                            }
                                        }
                                    }
                                    is ClarificationRequest.ProvideValue -> {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            OutlinedTextField(
                                                value = manualClarify,
                                                onValueChange = {
                                                    manualClarify = it
                                                    onUserInteraction()
                                                },
                                                placeholder = { Text(clar.hint) },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Button(
                                                onClick = {
                                                    if (manualClarify.isNotBlank()) {
                                                        onUserInteraction()
                                                        onClarificationReply(manualClarify)
                                                        manualClarify = ""
                                                    }
                                                }
                                            ) { Text("Go") }
                                        }
                                    }
                                }
                            }

                            if (msg.actions.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    msg.actions.forEach { act ->
                                        Surface(
                                            shape = RoundedCornerShape(18.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(18.dp))
                                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                                                .clickable {
                                                    onUserInteraction()
                                                    onActionClick(msg.id, act)
                                                }
                                        ) {
                                            Text(
                                                text = act.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun QuickCommandPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingBadge: String? = null
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (!leadingBadge.isNullOrBlank()) {
            Text(
                text = leadingBadge,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/** High-contrast Google-Assistant-style "Search screen" action chip. */
@Composable
fun SearchScreenPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 13.dp
) {
    val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Screenshot,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = contentColor
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Search screen",
                style = MaterialTheme.typography.labelLarge,
                color = contentColor
            )
        }
    }
}
