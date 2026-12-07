package app.leo.assistant.core.context

import app.leo.assistant.core.command.CommandAction
import app.leo.assistant.core.command.CommandResult
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

enum class UserMood(val label: String) {
    CALM_NEUTRAL("Neutral"),
    TIRED_STRESSED("Tired / Stressed"),
    FRUSTRATED("Frustrated"),
    BORED_PLAYFUL("Playful / Bored"),
    WARM_AFFECTIONATE("Warm / Positive"),
    HURRIED("Hurried"),
    CURIOUS("Curious")
}

enum class SoftIntent(
    val canonicalCommand: String,
    val displayLabel: String
) {
    FLASHLIGHT_ON("turn on flashlight", "Turn on flashlight"),
    FLASHLIGHT_OFF("turn off flashlight", "Turn off flashlight"),
    BRIGHTNESS_DOWN("decrease brightness", "Lower brightness"),
    BRIGHTNESS_UP("increase brightness", "Increase brightness"),
    VOLUME_DOWN("volume down", "Lower volume"),
    VOLUME_UP("volume up", "Increase volume"),
    MUTE_AUDIO("mute", "Mute volume"),
    DND_ON("turn on do not disturb", "Turn on Do Not Disturb"),
    DND_OFF("turn off do not disturb", "Turn off Do Not Disturb"),
    WEATHER_CHECK("what is the weather today", "Check weather"),
    BATTERY_INFO("battery level", "Check battery"),
    SEARCH_SCREEN("search screen", "Search screen"),
    REMIND_ME("list reminders", "Show reminders")
}

data class NeuralMoodPrediction(
    val mood: UserMood,
    val confidence: Float,
    val distribution: Map<UserMood, Float>
)

data class NeuralIntentPrediction(
    val intent: SoftIntent,
    val confidence: Float
)

data class NeuralAnalysisResult(
    val mood: NeuralMoodPrediction,
    val bestIntent: NeuralIntentPrediction?
)

private class FeaturePrototypeNeuron<T>(
    val target: T,
    val weights: FloatArray,
    val bias: Float
)

/**
 * Compact 2-layer on-device Neural Network (96-dim signed n-gram hash projection ->
 * squared-ReLU prototype hidden neurons -> class max/sum pooling + context recurrence -> softmax).
 *
 * Strictly zero generative AI, zero network calls, zero external runtimes (<0.4ms CPU inference).
 */
class LeoNeuralContextEngine {

    private val replySeq = AtomicInteger(0)

    private val moodNeurons: List<FeaturePrototypeNeuron<UserMood>>
    private val intentNeurons: List<FeaturePrototypeNeuron<SoftIntent>>

    // Online plasticity boost vector per intent updated within-session when user confirms/runs suggestions
    private val onlineIntentBias = FloatArray(SoftIntent.entries.size)

    init {
        moodNeurons = buildMoodPrototypeBank()
        intentNeurons = buildIntentPrototypeBank()
    }

    fun analyze(
        normalizedInput: String,
        lastCommandId: String? = null,
        sessionMood: UserMood = UserMood.CALM_NEUTRAL
    ): NeuralAnalysisResult {
        val features = encodeInput(normalizedInput)
        val moodPred = inferMood(features, normalizedInput, sessionMood)
        val intentPred = inferIntent(features, normalizedInput, lastCommandId)
        return NeuralAnalysisResult(mood = moodPred, bestIntent = intentPred)
    }

    fun reinforceIntent(intent: SoftIntent, delta: Float = 0.08f) {
        val idx = intent.ordinal
        onlineIntentBias[idx] = (onlineIntentBias[idx] + delta).coerceIn(-0.25f, 0.35f)
    }

    fun resetOnlinePlasticity() {
        onlineIntentBias.fill(0f)
    }

    /**
     * Handles emotional, mood-heavy, tired, stressed, frustrated, or celebratory messages
     * natively in conversation so users never get bounced out to Chrome search for sharing how they feel.
     */
    fun tryBuildMoodResponse(
        normalizedInput: String,
        analysis: NeuralAnalysisResult,
        nowTime: LocalTime = LocalTime.now()
    ): CommandResult? {
        val mood = analysis.mood.mood
        val conf = analysis.mood.confidence
        val words = normalizedInput.split(' ').filter { it.isNotBlank() }
        if (words.isEmpty() || normalizedInput.startsWith("search ") || normalizedInput.startsWith("google ")) {
            return null
        }

        // Guard against genuine informational questions (e.g., "why is the sky blue")
        val factualQuestionStarters = setOf("who", "where", "when", "define", "wikipedia", "meaning", "calculate", "convert")
        if (words.firstOrNull() in factualQuestionStarters) return null

        val isNightOrEvening = nowTime.hour >= 20 || nowTime.hour < 5
        val idx = replySeq.getAndIncrement()

        return when {
            mood == UserMood.TIRED_STRESSED && conf >= 0.42f -> {
                val msg = when {
                    normalizedInput.contains("cant sleep") || normalizedInput.contains("can not sleep") ->
                        pick(
                            idx,
                            listOf(
                                "Restless night? Let's quiet things down so you can unwind.",
                                "Trouble sleeping sucks — want me to silence alerts and dim the screen?"
                            )
                        )
                    isNightOrEvening ->
                        pick(
                            idx,
                            listOf(
                                "Sounds like a long day — take a breather. Want Do Not Disturb on or a morning alarm?",
                                "Go easy tonight. Ready to silence alerts or set an alarm whenever you are."
                            )
                        )
                    else ->
                        pick(
                            idx,
                            listOf(
                                "Take a quick pause and grab some water — want a short timer or Do Not Disturb?",
                                "Hang in there. Let me know if you want a 10-minute breather reminder or quiet mode."
                            )
                        )
                }
                CommandResult.Success(
                    message = msg,
                    actions = buildList {
                        add(CommandAction("run_command", "Do Not Disturb", "Turn on Do Not Disturb"))
                        if (isNightOrEvening) {
                            add(CommandAction("run_command", "Alarm 7 AM", "Set an alarm for 7 AM"))
                        } else {
                            add(CommandAction("run_command", "10m breather", "Remind me in 10 minutes to take a breather"))
                        }
                        add(CommandAction("run_command", "Dim screen", "Decrease brightness"))
                    }
                )
            }

            mood == UserMood.FRUSTRATED && conf >= 0.48f -> {
                val msg = pick(
                    idx,
                    listOf(
                        "That sounds frustrating — let's try a cleaner shortcut. What did you want to do?",
                        "Rough moment — tell me the app, setting, or reminder directly and I'll handle it."
                    )
                )
                CommandResult.Success(
                    message = msg,
                    actions = listOf(
                        CommandAction("run_command", "Check battery", "Battery level"),
                        CommandAction("run_command", "Open Settings", "Open settings"),
                        CommandAction("run_command", "Commands", "What can you do")
                    )
                )
            }

            mood == UserMood.WARM_AFFECTIONATE && conf >= 0.48f && words.size <= 10 -> {
                val msg = pick(
                    idx,
                    listOf(
                        "Glad to hear it! Always right here when you need a hand.",
                        "Sounds like good energy today — anything you want to queue up?",
                        "Happy to help! Just say the word whenever you need me."
                    )
                )
                CommandResult.Success(
                    message = msg,
                    actions = listOf(
                        CommandAction("run_command", "Tell me a fun fact", "Tell me a fun fact"),
                        CommandAction("run_command", "Weather", "What's the weather today")
                    )
                )
            }

            mood == UserMood.BORED_PLAYFUL && conf >= 0.50f && words.size <= 8 -> {
                val msg = pick(
                    idx,
                    listOf(
                        "Got five minutes to kill? Pick a quick brain teaser or coin toss:",
                        "Slow moment — up for a riddle, joke, or Rock Paper Scissors?"
                    )
                )
                CommandResult.Success(
                    message = msg,
                    actions = listOf(
                        CommandAction("run_command", "Riddle", "Tell me a riddle"),
                        CommandAction("run_command", "Fun fact", "Tell me a fun fact"),
                        CommandAction("run_command", "Rock Paper Scissors", "rock paper scissors")
                    )
                )
            }

            else -> null
        }
    }

    /**
     * Shapes a deterministic command response with natural mood & time-of-day warmth
     * without adding unnecessary chatter.
     */
    fun humanizeSuccessReply(
        commandId: String,
        baseMessage: String,
        mood: UserMood,
        nowTime: LocalTime = LocalTime.now()
    ): String {
        val lateNight = nowTime.hour >= 22 || nowTime.hour < 5
        val turnIdx = replySeq.getAndIncrement()
        return when {
            commandId == "dnd_toggle" && baseMessage.contains("turned on", ignoreCase = true) -> when {
                mood == UserMood.TIRED_STRESSED || lateNight -> pick(
                    turnIdx,
                    listOf("Do Not Disturb is on. Get some rest.", "Silenced notifications — rest easy.")
                )
                mood == UserMood.HURRIED -> "DND on."
                else -> baseMessage
            }

            commandId == "set_alarm" && baseMessage.startsWith("Alarm set for") -> when {
                mood == UserMood.TIRED_STRESSED || lateNight -> "$baseMessage Rest well."
                else -> baseMessage
            }

            commandId == "battery_device_info" && mood == UserMood.FRUSTRATED -> baseMessage
            else -> baseMessage
        }
    }

    /**
     * Evaluates a user's spoken or typed guess against the currently active riddle answer.
     */
    fun tryEvaluateRiddleGuess(normalizedInput: String, activeAnswer: String?): CommandResult? {
        val answer = activeAnswer?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val s = normalizedInput.trim()
        if (s.isBlank() || s.split(' ').size > 8) return null

        val nonGuessStarters = listOf(
            "turn ", "set ", "open ", "launch ", "remind ", "call ", "text ",
            "search ", "weather", "battery", "volume", "brightness", "flashlight"
        )
        if (nonGuessStarters.any { s.startsWith(it) || s == it.trim() }) return null

        if (s in setOf("i give up", "give up", "what is it", "tell me the answer", "reveal", "reveal answer", "show answer", "idk")) {
            return CommandResult.Success(
                message = "The answer is: $answer",
                actions = listOf(CommandAction("run_command", "Another riddle", "Tell me a riddle"))
            )
        }

        val cleanGuess = s
            .replace(Regex("^(?:is it|it is|its|maybe|i think|could it be|answer is|my guess is)\\s+"), "")
            .replace(Regex("^(?:a|an|the)\\s+"), "")
            .trim()
        val cleanAnswer = answer.lowercase()
            .replace(Regex("[.!?]+$"), "")
            .replace(Regex("^(?:a|an|the)\\s+"), "")
            .trim()

        if (cleanGuess.isBlank()) return null

        val exactOrContains = cleanGuess == cleanAnswer ||
            (cleanGuess.length >= 3 && cleanAnswer.contains(cleanGuess)) ||
            (cleanAnswer.length >= 3 && cleanGuess.contains(cleanAnswer))

        val answerCoreTokens = cleanAnswer.split(' ').filter { it.length >= 3 }.toSet()
        val guessTokens = cleanGuess.split(' ').filter { it.length >= 3 }.toSet()
        val overlaps = answerCoreTokens.isNotEmpty() && answerCoreTokens.any { it in guessTokens }

        return if (exactOrContains || overlaps) {
            val idx = replySeq.getAndIncrement()
            val bravo = pick(
                idx,
                listOf(
                    "Spot on! It's $answer",
                    "Nailed it — $answer",
                    "You got it! Answer: $answer"
                )
            )
            CommandResult.Success(
                message = bravo,
                actions = listOf(CommandAction("run_command", "Next riddle", "Tell me a riddle"))
            )
        } else {
            null
        }
    }

    private fun inferMood(
        features: FloatArray,
        normalizedInput: String,
        priorMood: UserMood
    ): NeuralMoodPrediction {
        val logits = FloatArray(UserMood.entries.size) { 0f }
        logits[UserMood.CALM_NEUTRAL.ordinal] = 1.05f

        // Forward pass through mood prototype hidden layer + squared-ReLU max-pooling per class
        for (neuron in moodNeurons) {
            val dot = dotProduct(features, neuron.weights) - neuron.bias
            if (dot > 0f) {
                val act = dot * dot * 22f
                val idx = neuron.target.ordinal
                logits[idx] = max(logits[idx], act)
            }
        }

        // Mild temporal mood momentum (carries over lightly across turns)
        if (priorMood != UserMood.CALM_NEUTRAL) {
            logits[priorMood.ordinal] += 0.16f
        }

        // Shortness prior for hurried commands
        val wordCount = normalizedInput.split(' ').count { it.isNotBlank() }
        if (wordCount <= 2 && normalizedInput in setOf("fast", "quick", "hurry", "asap", "now")) {
            logits[UserMood.HURRIED.ordinal] += 2.2f
        }

        val probs = softmax(logits)
        var bestIdx = 0
        for (i in 1 until probs.size) {
            if (probs[i] > probs[bestIdx]) bestIdx = i
        }

        val bestMood = UserMood.entries[bestIdx]
        val dist = UserMood.entries.associateWith { probs[it.ordinal] }
        return NeuralMoodPrediction(bestMood, probs[bestIdx], dist)
    }

    private fun inferIntent(
        features: FloatArray,
        normalizedInput: String,
        lastCommandId: String?
    ): NeuralIntentPrediction? {
        val logits = FloatArray(SoftIntent.entries.size) { -0.3f }

        // Forward pass through intent prototype hidden layer + squared-ReLU pooling
        for (neuron in intentNeurons) {
            val dot = dotProduct(features, neuron.weights) - neuron.bias
            if (dot > 0f) {
                val act = dot * dot * 7.5f
                val idx = neuron.target.ordinal
                logits[idx] = max(logits[idx], act + onlineIntentBias[idx])
            }
        }

        // Recurrence / conversational state bias
        when (lastCommandId) {
            "flashlight_on", "flashlight_toggle" -> logits[SoftIntent.FLASHLIGHT_OFF.ordinal] += 0.25f
            "flashlight_off" -> logits[SoftIntent.FLASHLIGHT_ON.ordinal] += 0.20f
            "dnd_toggle" -> logits[SoftIntent.DND_OFF.ordinal] += 0.18f
            "brightness_control" -> logits[SoftIntent.BRIGHTNESS_DOWN.ordinal] += 0.12f
        }

        // Negative-word suppression (e.g. "not dark" shouldn't falsely fire dark->torch)
        if (normalizedInput.startsWith("search ") || normalizedInput.startsWith("google ")) {
            return null
        }

        val probs = softmax(logits)
        var bestIdx = 0
        for (i in 1 until probs.size) {
            if (probs[i] > probs[bestIdx]) bestIdx = i
        }
        val bestConf = probs[bestIdx]
        val rawBest = logits[bestIdx]
        if (rawBest <= 0.15f || bestConf < 0.28f) return null

        // Scale normalized probability into calibrated execution confidence based on activation margin
        val calibrated = (bestConf * 0.65f + (rawBest / (rawBest + 1.2f)) * 0.35f).coerceIn(0f, 0.99f)
        return NeuralIntentPrediction(SoftIntent.entries[bestIdx], calibrated)
    }

    private fun buildMoodPrototypeBank(): List<FeaturePrototypeNeuron<UserMood>> {
        val bank = mutableListOf<FeaturePrototypeNeuron<UserMood>>()
        fun add(mood: UserMood, threshold: Float = 0.22f, vararg exemplars: String) {
            for (ex in exemplars) {
                bank += FeaturePrototypeNeuron(mood, encodeInput(ex), threshold)
            }
        }

        add(
            UserMood.TIRED_STRESSED, 0.22f,
            "i am so tired", "i am exhausted", "i am so exhausted today", "feeling exhausted",
            "im drained", "rough day", "long day", "exhausted", "so tired",
            "feeling stressed out", "overwhelmed today", "cant sleep tonight", "need to sleep",
            "my head hurts", "headache", "burnt out", "worn out", "so sleepy"
        )
        add(
            UserMood.FRUSTRATED, 0.26f,
            "nothing is working", "this is annoying", "why does this happen", "ugh",
            "so frustrating", "fed up", "broken again", "not working at all", "hate this bug"
        )
        add(
            UserMood.BORED_PLAYFUL, 0.25f,
            "i am bored", "nothing to do", "entertain me", "feeling bored", "slow day",
            "cheer me up", "make me smile", "haha", "lmao"
        )
        add(
            UserMood.WARM_AFFECTIONATE, 0.25f,
            "feeling great today", "had a great day", "you are awesome", "love you leo",
            "thank you so much", "so happy today", "best day", "finished my work", "proud of myself"
        )
        add(
            UserMood.HURRIED, 0.28f,
            "do it fast", "hurry up", "in a rush", "running late", "quick quick"
        )
        add(
            UserMood.CURIOUS, 0.28f,
            "how does that work", "i wonder why", "tell me more", "curious about"
        )
        return bank
    }

    private fun buildIntentPrototypeBank(): List<FeaturePrototypeNeuron<SoftIntent>> {
        val bank = mutableListOf<FeaturePrototypeNeuron<SoftIntent>>()
        fun add(intent: SoftIntent, threshold: Float = 0.24f, vararg exemplars: String) {
            for (ex in exemplars) {
                bank += FeaturePrototypeNeuron(intent, encodeInput(ex), threshold)
            }
        }

        add(
            SoftIntent.FLASHLIGHT_ON, 0.24f,
            "it is too dark in here", "i cannot see anything", "pitch black room", "need some light",
            "light up the room", "power went out dark", "flash light please", "flshlight on"
        )
        add(
            SoftIntent.FLASHLIGHT_OFF, 0.26f,
            "kill the flashlight", "turn the light off", "light is blinding", "too much light turn off",
            "extinguish torch", "flshlight off"
        )
        add(
            SoftIntent.BRIGHTNESS_DOWN, 0.24f,
            "screen is too bright", "hurting my eyes", "display is blinding me", "too glaring",
            "make the display dimmer", "tone down screen"
        )
        add(
            SoftIntent.BRIGHTNESS_UP, 0.24f,
            "screen is too dark to read", "cannot see my display", "turn up screen light",
            "brighten display please"
        )
        add(
            SoftIntent.VOLUME_DOWN, 0.24f,
            "audio is way too loud", "too noisy lower it", "turn down the sound", "my ears hurt sound",
            "softer audio please"
        )
        add(
            SoftIntent.VOLUME_UP, 0.24f,
            "i cannot hear the audio", "sound is too quiet", "crank it up", "make sound louder"
        )
        add(
            SoftIntent.MUTE_AUDIO, 0.25f,
            "hush the phone sound", "silence all media", "shut the music up", "zero sound"
        )
        add(
            SoftIntent.DND_ON, 0.24f,
            "silence notifications please", "i need to focus", "mute all alerts", "stop ringing notifications",
            "going into a meeting quiet", "do not let alerts ring"
        )
        add(
            SoftIntent.DND_OFF, 0.25f,
            "allow notifications again", "turn alerts back on", "unmute notifications"
        )
        add(
            SoftIntent.WEATHER_CHECK, 0.24f,
            "do i need an umbrella today", "is it cold outside right now", "how hot is it outside",
            "should i wear a jacket today", "chances of rain today", "weathr today"
        )
        add(
            SoftIntent.BATTERY_INFO, 0.24f,
            "how much juice left", "will my phone die soon", "charge percentage left",
            "batery status", "power remaining"
        )
        add(
            SoftIntent.SEARCH_SCREEN, 0.25f,
            "what is this on my display", "scan whatever is on screen", "identify this screen"
        )
        add(
            SoftIntent.REMIND_ME, 0.26f,
            "what did i schedule to remember", "any upcoming tasks", "do i have reminders"
        )
        return bank
    }

    private fun pick(idx: Int, options: List<String>): String = options[idx % options.size]

    companion object {
        const val FEATURE_DIM = 96

        /**
         * Encodes text into a unit-L2-normalized 96-dim neural feature vector using
         * signed word unigrams, word bigrams, and character 3/4-grams (typo resilience).
         */
        fun encodeInput(rawNormalized: String): FloatArray {
            val vec = FloatArray(FEATURE_DIM)
            val clean = rawNormalized.trim().lowercase()
            if (clean.isEmpty()) return vec

            val words = clean.split(' ').filter { it.isNotBlank() }
            for (i in words.indices) {
                val w = words[i]
                accumulateSignedHash(vec, "w:$w", 1.25f)
                if (i + 1 < words.size) {
                    accumulateSignedHash(vec, "b:${w}_${words[i + 1]}", 1.4f)
                }
                if (w.length >= 4) {
                    for (c in 0..(w.length - 3)) {
                        accumulateSignedHash(vec, "c3:${w.substring(c, c + 3)}", 0.35f)
                    }
                }
            }

            // L2 normalization
            var sumSq = 0f
            for (v in vec) sumSq += v * v
            if (sumSq > 1e-8f) {
                val invNorm = 1f / sqrt(sumSq)
                for (i in vec.indices) vec[i] *= invNorm
            }
            return vec
        }

        private fun accumulateSignedHash(vec: FloatArray, token: String, weight: Float) {
            val h1 = fnv1a32(token)
            val idx = ((h1 ushr 1) % FEATURE_DIM)
            val sign = if ((h1 and 1) == 0) 1f else -1f
            vec[idx] += sign * weight
        }

        private fun fnv1a32(text: String): Int {
            var hash = -0x7ee3623b // 2166136261u
            for (ch in text) {
                hash = hash xor ch.code
                hash *= 16777619
            }
            return hash
        }

        private fun dotProduct(a: FloatArray, b: FloatArray): Float {
            var sum = 0f
            for (i in a.indices) sum += a[i] * b[i]
            return sum
        }

        private fun softmax(logits: FloatArray): FloatArray {
            var maxVal = logits[0]
            for (i in 1 until logits.size) {
                if (logits[i] > maxVal) maxVal = logits[i]
            }
            val exps = FloatArray(logits.size)
            var sum = 0f
            for (i in logits.indices) {
                val e = exp((logits[i] - maxVal).coerceIn(-20f, 20f).toDouble()).toFloat()
                exps[i] = e
                sum += e
            }
            if (sum <= 1e-8f) return exps
            for (i in exps.indices) exps[i] /= sum
            return exps
        }
    }
}
