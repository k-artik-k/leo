package app.leo.assistant.ui.components

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import app.leo.assistant.ui.theme.LeoControlShape
import app.leo.assistant.ui.theme.LocalLeoMetrics
import kotlin.math.PI
import kotlin.math.sin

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
    val accentColor = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val corner = w * 0.14f
        drawRoundRect(
            color = Color(0xFF1C2026),
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(corner, corner)
        )
        val stroke = (w * 0.14f).coerceAtLeast(1.8.dp.toPx())
        drawRect(
            color = Color(0xFFF8FAFC),
            topLeft = Offset(w * 0.26f, h * 0.22f),
            size = Size(stroke, h * 0.56f)
        )
        drawRect(
            color = Color(0xFFF8FAFC),
            topLeft = Offset(w * 0.26f, h * 0.64f),
            size = Size(w * 0.48f, stroke)
        )
        drawRect(
            color = accentColor,
            topLeft = Offset(w * 0.60f, h * 0.22f),
            size = Size(w * 0.14f, h * 0.14f)
        )
    }
}

@Composable
fun LeoClassicHorizonBar(
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val barThickness by animateDpAsState(
        targetValue = if (active) 2.dp else 1.dp,
        animationSpec = tween(durationMillis = 180),
        label = "horizon_thickness"
    )
    val barColor by animateColorAsState(
        targetValue = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        animationSpec = tween(durationMillis = 180),
        label = "horizon_color"
    )
    HorizontalDivider(
        modifier = modifier.fillMaxWidth(),
        thickness = barThickness,
        color = barColor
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
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val animate = !metrics.reducedMotion && metrics.animationIntensity != AnimationIntensity.OFF

    val phase = if (animate && (isListening || isSpeaking)) {
        val transition = rememberInfiniteTransition(label = "leo_audio_wave")
        val p by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (metrics.animationIntensity == AnimationIntensity.SUBTLE) 1100 else 720,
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

    val clampedTarget = if (isListening || isSpeaking) audioLevel.coerceIn(0.12f, 1f) else 0.08f
    val dampedLevel by animateFloatAsState(
        targetValue = clampedTarget,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "damped_audio_level"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
    ) {
        val w = this.size.width
        val h = this.size.height
        val cy = h / 2f

        if (isListening && listeningStyle == ListeningAnimStyle.MINIMAL_LINE) {
            val span = w * (0.28f + 0.56f * dampedLevel)
            drawLine(
                color = primary,
                start = Offset((w - span) / 2f, cy),
                end = Offset((w + span) / 2f, cy),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Butt
            )
            return@Canvas
        }

        if (isListening && listeningStyle == ListeningAnimStyle.PULSE_RING) {
            val baseR = h * 0.24f
            val extra = h * 0.16f * dampedLevel * (0.65f + 0.35f * sin(phase))
            drawRect(
                color = primary.copy(alpha = 0.22f),
                topLeft = Offset(w / 2f - (baseR + extra), cy - (baseR + extra)),
                size = Size((baseR + extra) * 2f, (baseR + extra) * 2f)
            )
            drawRect(
                color = primary,
                topLeft = Offset(w / 2f - baseR * 0.65f, cy - baseR * 0.65f),
                size = Size(baseR * 1.3f, baseR * 1.3f)
            )
            return@Canvas
        }

        val count = 5
        val spacing = 9.5.dp.toPx()
        val barW = 4.dp.toPx()
        val envelope = listOf(0.58f, 0.86f, 1.0f, 0.86f, 0.58f)
        val startX = (w - (count - 1) * spacing) / 2f
        val barColor = if (isListening || isSpeaking) primary else muted

        for (i in 0 until count) {
            val wave = if (isListening || isSpeaking) {
                val amp = if (isListening) dampedLevel else 0.72f
                (((sin(phase + i * 0.85f) + 1f) / 2f) * amp * envelope[i])
            } else {
                0f
            }

            if (isListening || (isSpeaking && speakingStyle == SpeakingAnimStyle.BAR_EQUALIZER)) {
                val barH = (barW + h * 0.68f * wave).coerceIn(barW, h * 0.88f)
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(startX + i * spacing - barW / 2f, cy - barH / 2f),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                )
            } else {
                val offsetY = if (isSpeaking && speakingStyle == SpeakingAnimStyle.WAVE_DOTS) {
                    (sin(phase + i * 0.85f) * 4.dp.toPx() * envelope[i])
                } else 0f
                drawRect(
                    color = barColor,
                    topLeft = Offset(startX + i * spacing - barW / 2f, cy + offsetY - barW / 2f),
                    size = Size(barW, barW)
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
    size: Dp = 48.dp
) {
    val metrics = LocalLeoMetrics.current
    val shape = RoundedCornerShape(metrics.cornerRadius)
    val bg = if (isListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val fg = if (isListening) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val borderCol = if (isListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline

    Surface(
        modifier = modifier
            .size(size)
            .clip(shape)
            .border(1.dp, borderCol, shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = bg,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isListening) {
                Canvas(modifier = Modifier.size(size * 0.48f)) {
                    val w = this.size.width
                    val h = this.size.height
                    val barW = 3.dp.toPx()
                    val step = w / 4f
                    val heights = listOf(0.45f, 0.85f, 0.58f, 0.72f)
                    heights.forEachIndexed { idx, frac ->
                        val bh = h * frac
                        drawRect(
                            color = fg,
                            topLeft = Offset(step * idx + (step - barW) / 2f, (h - bh) / 2f),
                            size = Size(barW, bh)
                        )
                    }
                }
            } else {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = "Speak",
                    tint = fg,
                    modifier = Modifier.size(size * 0.44f)
                )
            }
        }
    }
}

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
                        .height(44.dp)
                        .clip(LeoControlShape)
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
                        size = 44.dp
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
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}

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
    val metrics = LocalLeoMetrics.current
    val shape = RoundedCornerShape(metrics.cornerRadius)
    var manualClarify by remember(msg.id) { mutableStateOf("") }
    val isUser = msg.sender == MessageSender.USER

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        if (isUser) {
            Surface(
                shape = shape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .widthIn(max = 290.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            ) {
                Text(
                    text = msg.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        } else {
            val accentStripe = when (msg.kind) {
                MessageKind.ERROR -> MaterialTheme.colorScheme.error
                MessageKind.CONFIRMATION, MessageKind.CLARIFICATION, MessageKind.PERMISSION -> MaterialTheme.colorScheme.primary
                MessageKind.SUCCESS -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                else -> MaterialTheme.colorScheme.outline
            }
            Surface(
                shape = shape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(24.dp)
                            .align(Alignment.Top)
                            .padding(top = 12.dp)
                            .background(accentStripe)
                    )
                    Column(modifier = Modifier.padding(start = 10.dp, top = 12.dp, end = 12.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        LeoBrandMark(size = 16.dp, modifier = Modifier.padding(top = 4.dp))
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
                                    Button(shape = shape, onClick = onConfirm) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Confirm")
                                    }
                                    OutlinedButton(shape = shape, onClick = onCancel) { Text("Cancel") }
                                }
                            }

                            if (msg.missingPermissions.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                FilledTonalButton(
                                    shape = shape,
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
                                                OutlinedButton(
                                                    shape = shape,
                                                    onClick = { onClarificationReply(opt.value) }
                                                ) {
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
                                                shape = shape,
                                                placeholder = { Text(clar.hint) },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Button(
                                                shape = shape,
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
                                            shape = shape,
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            shadowElevation = 0.dp,
                                            tonalElevation = 0.dp,
                                            modifier = Modifier
                                                .clip(shape)
                                                .border(1.dp, MaterialTheme.colorScheme.outline, shape)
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
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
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
}

@Composable
fun QuickCommandPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingBadge: String? = null
) {
    val metrics = LocalLeoMetrics.current
    val shape = RoundedCornerShape(metrics.cornerRadius)
    Row(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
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

@Composable
fun SearchScreenPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 11.dp
) {
    val metrics = LocalLeoMetrics.current
    val shape = RoundedCornerShape(metrics.cornerRadius)
    val contentColor = MaterialTheme.colorScheme.primary
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = modifier
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.primary, shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 6.dp),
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
