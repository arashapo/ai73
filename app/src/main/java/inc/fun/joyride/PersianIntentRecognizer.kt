package inc.`fun`.joyride

/**
 * Stage 1 of the shared Persian language pipeline: intent recognition.
 *
 * This is an offline, deterministic recognizer, not an LLM and not a claim of
 * unrestricted natural-language understanding. It identifies the requested
 * action from the combination of action verbs and their target nouns. Later
 * stages can attach entities, negation, conditions and an execution plan.
 */
internal object PersianIntentRecognizer {
    enum class Intent {
        OPEN_APP, SEND_SMS, READ_SMS, CALL, VOLUME_UP, VOLUME_DOWN, VOLUME_MUTE,
        SPEAKER_ON, SPEAKER_OFF, BRIGHTNESS_UP, BRIGHTNESS_DOWN, COPY_SCREEN,
        MUSIC, WEB_SEARCH, MESSENGER, UNKNOWN
    }

    /** Stage 2: semantic roles connecting an action to the thing it acts on. */
    data class SemanticFrame(
        val intent: Intent,
        val action: String,
        val target: String,
        val relation: String,
        val originalText: String
    )

    data class Recognition(
        val intent: Intent,
        val confidence: Float,
        val evidence: List<String>,
        val frame: SemanticFrame? = null
    )

    private fun hasAny(text: String, phrases: List<String>) = phrases.any(text::contains)

    /** Stage 3: typed entities extracted from the recognized action and its roles. */
    data class CommandEntities(
        val contactName: String? = null,
        val phoneNumber: String? = null,
        val appName: String? = null,
        val messageBody: String? = null,
        val searchQuery: String? = null,
        val settingTarget: String? = null
    )

    fun extractEntities(input: String, recognition: Recognition = recognize(input)): CommandEntities {
        val normalized = PersianCommandEngine.normalize(input)
        val frameTarget = recognition.frame?.target.orEmpty()
        val numberMatch = Regex("""(?:\+?\d[\d\s().-]{5,}\d)""").find(normalized)
        val phone = numberMatch?.value?.replace(Regex("""[^0-9+]"""), "")
            ?.takeIf { it.count { ch -> ch.isDigit() } >= 7 }

        // Preserve the message body exactly as spoken; normalize only for matching.
        val bodyMatch = Regex("""(?:متن(?:ش)?(?: اینه| این است)?|بگو|بنویس)\s*[:：،]?\s*(.+)$""", RegexOption.IGNORE_CASE)
            .find(input.trim())
        val body = bodyMatch?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }

        fun cleanTarget(value: String): String? = value
            .replace(Regex("""^(?:به|برای|واسه|واسه ی|برایِ)\s*"""), "")
            .replace(Regex("""^(?:برنامه|اپلیکیشن|اپ)\s+"""), "")
            .trim()
            .takeIf { it.isNotBlank() }

        val target = cleanTarget(frameTarget)
        return when (recognition.intent) {
            Intent.CALL -> CommandEntities(contactName = target?.takeUnless { phone != null }, phoneNumber = phone)
            Intent.SEND_SMS -> CommandEntities(contactName = target?.takeUnless { phone != null }, phoneNumber = phone, messageBody = body)
            Intent.OPEN_APP -> CommandEntities(appName = target)
            Intent.WEB_SEARCH, Intent.MUSIC -> CommandEntities(searchQuery = target)
            Intent.VOLUME_UP, Intent.VOLUME_DOWN, Intent.VOLUME_MUTE -> CommandEntities(settingTarget = "volume")
            Intent.BRIGHTNESS_UP, Intent.BRIGHTNESS_DOWN -> CommandEntities(settingTarget = "brightness")
            Intent.SPEAKER_ON, Intent.SPEAKER_OFF -> CommandEntities(settingTarget = "speaker")
            Intent.COPY_SCREEN -> CommandEntities(settingTarget = "screen_text")
            else -> CommandEntities()
        }
    }


    private fun buildSemanticFrame(intent: Intent, text: String): SemanticFrame {
        val actionPhrases = when (intent) {
            Intent.OPEN_APP -> listOf("بازش کن", "باز کن", "اجراش کن", "اجرا کن", "راه بنداز", "بیار بالا", "بیارش بالا", "برو داخل", "برو توی", "برو تو")
            Intent.SEND_SMS -> listOf("پیامک بفرست", "پیامک بده", "اس ام اس بفرست", "اس ام اس بده", "پیام بفرست", "پیام بده", "ارسال کن")
            Intent.READ_SMS -> listOf("برام بخون", "بخون", "بخوان", "نمایش بده", "نشون بده")
            Intent.CALL -> listOf("تماس برقرار کن", "تماس بگیر", "شماره گیری کن", "زنگ بزن", "تلفن کن")
            Intent.VOLUME_UP, Intent.BRIGHTNESS_UP -> listOf("زیاد کن", "بیشتر کن", "بالا ببر", "بلندتر کن")
            Intent.VOLUME_DOWN, Intent.BRIGHTNESS_DOWN -> listOf("کم کن", "کمتر کن", "پایین بیار", "پایین ببر")
            Intent.VOLUME_MUTE, Intent.SPEAKER_OFF -> listOf("خاموش کن", "قطع کن", "بی صدا کن")
            Intent.SPEAKER_ON -> listOf("روشن کن", "فعال کن", "وصل کن")
            Intent.COPY_SCREEN -> listOf("کپی کن", "کپی")
            Intent.MUSIC -> listOf("پخش کن", "اجرا کن", "بذار", "بزار", "پیدا کن")
            Intent.WEB_SEARCH -> listOf("جستجو کن", "سرچ کن", "بگرد", "پیدا کن")
            Intent.MESSENGER -> listOf("تایپ کن", "بنویس", "پیام بده")
            Intent.UNKNOWN -> emptyList()
        }
        val action = actionPhrases.sortedByDescending { it.length }.firstOrNull { text.contains(it) }.orEmpty()
        var target = text
        if (action.isNotBlank()) {
            target = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(action) + "(?![\\p{L}\\p{N}])").replace(target, " ")
        }
        target = target
            .replace(Regex("^(?:لطفا |لطفاً |خواهشا |میشه |می شه |می تونی |میتونی )"), "")
            .replace(Regex("\\b(?:رو|را|به|با|برای من|برای|برام|برنامه|اپلیکیشن|اپ|کن|بکن|الان|همین الان)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '،', '.', '؟', '?')
        return SemanticFrame(intent, action, target, "ACTION_TO_TARGET", text)
    }

    fun recognize(input: String): Recognition {
        val text = PersianCommandEngine.normalize(input)
        if (text.isBlank()) return Recognition(Intent.UNKNOWN, 0f, emptyList())

        fun result(intent: Intent, confidence: Float, vararg evidence: String): Recognition {
            val frame = buildSemanticFrame(intent, text)
            return Recognition(intent, confidence, evidence.toList(), frame)
        }

        val openVerb = hasAny(text, listOf(
            "باز کن", "بازش کن", "اجرا کن", "اجراش کن", "راه بنداز",
            "بیار بالا", "بیارش بالا", "بیار جلو", "برو تو", "برو توی",
            "برو داخل", "وارد شو", "فعال کن"
        ))
        val sendVerb = hasAny(text, listOf(
            "پیامک بفرست", "پیامک بده", "اس ام اس بفرست", "اس ام اس بده",
            "پیام بفرست", "پیام بده", "متن بفرست", "ارسال کن"
        ))
        val messageTarget = hasAny(text, listOf("پیامک", "اس ام اس", "sms", "پیام"))
        val readVerb = hasAny(text, listOf("بخون", "بخوان", "برام بخون", "نشون بده", "نمایش بده"))
        val callVerb = hasAny(text, listOf(
            "زنگ بزن", "تماس بگیر", "تماس برقرار کن", "تلفن کن",
            "شماره گیری کن", "شماره‌گیری کن", "شماره رو بگیر"
        ))
        val callTarget = hasAny(text, listOf("تماس", "زنگ", "تلفن", "شماره"))

        // Distinguish opening the messaging application from sending/reading a message.
        if (openVerb && messageTarget) return result(Intent.OPEN_APP, .99f, "open verb", "messaging app target")
        if (messageTarget && readVerb) return result(Intent.READ_SMS, .94f, "message target", "read verb")
        if (messageTarget && sendVerb) return result(Intent.SEND_SMS, .96f, "message target", "send verb")
        if (callVerb && callTarget) return result(Intent.CALL, .96f, "call verb", "call target")
        if (openVerb) return result(Intent.OPEN_APP, .90f, "open verb")

        if (hasAny(text, listOf("اسپیکر", "بلندگوی مکالمه", "بلندگو"))) {
            if (hasAny(text, listOf("روشن", "فعال", "وصل"))) return result(Intent.SPEAKER_ON, .93f, "speaker target", "enable verb")
            if (hasAny(text, listOf("خاموش", "غیرفعال", "قطع"))) return result(Intent.SPEAKER_OFF, .93f, "speaker target", "disable verb")
        }

        if (hasAny(text, listOf("نور صفحه", "روشنایی صفحه", "نور نمایشگر", "روشنایی نمایشگر"))) {
            if (hasAny(text, listOf("زیاد", "بیشتر", "بالا"))) return result(Intent.BRIGHTNESS_UP, .91f, "brightness target", "increase verb")
            if (hasAny(text, listOf("کم", "پایین", "کمتر"))) return result(Intent.BRIGHTNESS_DOWN, .91f, "brightness target", "decrease verb")
        }

        if (hasAny(text, listOf("صدای گوشی", "صدای موبایل", "ولوم", "صدا رو", "صدا را"))) {
            if (hasAny(text, listOf("زیاد", "بیشتر", "بالا", "بلندتر"))) return result(Intent.VOLUME_UP, .90f, "volume target", "increase verb")
            if (hasAny(text, listOf("کم", "کمتر", "پایین", "آروم"))) return result(Intent.VOLUME_DOWN, .90f, "volume target", "decrease verb")
            if (hasAny(text, listOf("قطع", "خاموش", "بی صدا", "سایلنت"))) return result(Intent.VOLUME_MUTE, .90f, "volume target", "mute verb")
        }

        if (hasAny(text, listOf("متن صفحه", "این متن", "متن رو کپی", "متن را کپی"))) {
            if (hasAny(text, listOf("کپی", "کپی کن", "بردار"))) return result(Intent.COPY_SCREEN, .92f, "screen text target", "copy verb")
        }
        if (hasAny(text, listOf("مسنجر")) && hasAny(text, listOf("تایپ", "بنویس", "پیام"))) {
            return result(Intent.MESSENGER, .88f, "messenger target", "typing/message verb")
        }
        if (hasAny(text, listOf("آهنگ", "موزیک", "موسیقی")) &&
            hasAny(text, listOf("پخش", "اجرا", "بذار", "بزار", "پیدا کن"))) {
            return result(Intent.MUSIC, .86f, "music target", "play/search verb")
        }
        if (hasAny(text, listOf("جستجو", "سرچ", "بگرد", "پیدا کن", "search"))) {
            return result(Intent.WEB_SEARCH, .82f, "search verb")
        }
        return result(Intent.UNKNOWN, 0f)
    }
}


/** Stage 4: block negated actions and request clarification for unsafe ambiguity. */
internal object PersianCommandGuard {
    enum class Decision { ALLOW, NEGATED, CONDITIONAL, AMBIGUOUS }

    private val actionSignals = listOf(
        "باز کن", "اجرا کن", "تماس بگیر", "زنگ بزن", "پیامک بفرست",
        "پیامک بده", "پیام بفرست", "پیام بده", "زیاد کن", "کم کن",
        "روشن کن", "خاموش کن", "پخش کن", "جستجو کن", "سرچ کن",
        "کپی کن", "بخون", "بخوان"
    )

    fun evaluate(input: String): Decision {
        val text = PersianCommandEngine.normalize(input)
        if (text.isBlank()) return Decision.ALLOW

        val negatedPhrases = listOf(
            "زیاد نکن", "بالا نبر", "کم نکن", "پایین نیار",
            "خاموش نکن", "روشن نکن", "باز نکن", "بازش نکن",
            "اجرا نکن", "تماس نگیر", "زنگ نزن", "تلفن نکن",
            "پیامک نفرست", "پیامک نده", "پیام نده", "پیام نفرست",
            "پخش نکن", "جستجو نکن", "سرچ نکن", "کپی نکن",
            "اسپیکر رو روشن نکن", "اسپیکر را روشن نکن"
        )
        if (negatedPhrases.any(text::contains)) return Decision.NEGATED

        val refusal = listOf("نمی خواهم", "نمیخوام", "نمی خوام", "نمیخواهم", "قصد ندارم", "نمیخوام که")
        if (refusal.any(text::contains) && actionSignals.any(text::contains)) return Decision.NEGATED

        val hasAction = actionSignals.any(text::contains)
        // "اگر میشه" is a polite request, not a logical prerequisite.
        // It may appear before or after the requested action.
        val politeConditional = listOf(
            "اگه میشه", "اگه می شه", "اگر میشه", "اگر می شه",
            "اگر ممکنه", "اگه ممکنه", "اگر امکانش هست", "اگه امکانش هست"
        ).any(text::contains)
        val hasCondition = listOf("اگر ", "اگه ", "به شرطی که ", "در صورتی که ", "مگر اینکه ")
            .any(text::contains)
        if (hasAction && hasCondition && !politeConditional) return Decision.CONDITIONAL

        val hasUp = listOf("زیاد", "بیشتر", "بالا", "بلندتر", "روشن").any(text::contains)
        val hasDown = listOf("کمتر", "کم ", "پایین", "آروم", "خاموش").any(text::contains)
        val sameControl = listOf("صدا", "ولوم", "نور صفحه", "روشنایی", "اسپیکر", "بلندگو")
            .any(text::contains)
        if (sameControl && hasUp && hasDown) return Decision.AMBIGUOUS

        if (text.contains("باز کن") && (text.contains("ببند") || text.contains("بسته کن"))) {
            return Decision.AMBIGUOUS
        }
        return Decision.ALLOW
    }
}


/** Stage 5: builds an ordered plan for independent, locally verifiable settings actions. */
internal object PersianCommandPlanner {
    data class Step(val index: Int, val text: String, val intent: PersianIntentRecognizer.Intent)
    data class Plan(val steps: List<Step>)

    private val settingsIntents = setOf(
        PersianIntentRecognizer.Intent.VOLUME_UP,
        PersianIntentRecognizer.Intent.VOLUME_DOWN,
        PersianIntentRecognizer.Intent.VOLUME_MUTE,
        PersianIntentRecognizer.Intent.BRIGHTNESS_UP,
        PersianIntentRecognizer.Intent.BRIGHTNESS_DOWN
    )
    private val terminalIntents = setOf(
        PersianIntentRecognizer.Intent.OPEN_APP,
        PersianIntentRecognizer.Intent.CALL,
        PersianIntentRecognizer.Intent.SEND_SMS
    )

    fun create(input: String): Plan? {
        val separators = Regex("""\s*(?:و سپس|و بعدش|و بعد|بعدش|سپس|بعد از اون|بعد از آن)\s*""")
        val parts = separators.split(input.trim()).map { it.trim().trim(',', '،', '.', '؛') }
        if (parts.size < 2 || parts.size > 20 || parts.any { it.isBlank() }) return null

        val steps = parts.mapIndexed { index, part ->
            if (PersianCommandGuard.evaluate(part) != PersianCommandGuard.Decision.ALLOW) return null
            val intent = PersianIntentRecognizer.recognize(part).intent
            // App launch, call and SMS are allowed only as the final step. They
            // may change foreground context or require a spoken confirmation.
            val isLast = index == parts.lastIndex
            if (intent !in settingsIntents && !(isLast && intent in terminalIntents)) return null
            Step(index + 1, part, intent)
        }
        return Plan(steps)
    }
}
