package inc.`fun`.joyride

/**
 * Android adaptation of Freefall's command grammar and safety boundary.
 *
 * Parses only explicit, supported command forms. It is deliberately not a
 * general-purpose natural-language parser; unknown commands remain unknown.
 */
internal object FreefallCommandGrammar {
    enum class Operation {
        OPEN_APP, CLICK_TEXT, TYPE_TEXT, SCROLL_UP, SCROLL_DOWN,
        READ_SCREEN, COPY_SCREEN, BACK, HOME, WAIT
    }

    data class Command(
        val operation: Operation,
        val target: String? = null,
        val payload: String? = null,
        val source: String
    )

    enum class Safety { ALLOW, REQUIRE_CONFIRMATION, BLOCK_NEGATED, BLOCK_CONDITIONAL, ASK_CLARIFICATION }

    fun splitSequence(input: String): List<String> {
        val separators = Regex("""\s*(?:و سپس|و بعدش|و بعد|بعدش|سپس|بعد از اون|بعد از آن)\s*""")
        return separators.split(input.trim())
            .map { it.trim().trim(',', '،', '.', '؛') }
            .filter { it.isNotBlank() }
    }

    fun parse(input: String): Command? {
        val text = PersianCommandEngine.normalize(input).trim()
        if (text.isBlank()) return null

        fun capture(pattern: String): String? =
            Regex(pattern, RegexOption.IGNORE_CASE).find(text)?.groupValues?.getOrNull(1)
                ?.trim()?.trim('،', ',', '.', '؟', '?')?.takeIf { it.isNotBlank() }

        capture("""^(?:برنامه|اپلیکیشن|اپ)?\s*(.+?)\s+(?:رو|را)\s+(?:باز کن|اجرا کن|بیار بالا)$""")?.let {
            return Command(Operation.OPEN_APP, target = it, source = input)
        }
        capture("""^(?:روی|رو|دکمه|گزینه)\s+(.+?)\s+(?:کلیک کن|بزن|انتخاب کن)$""")?.let {
            return Command(Operation.CLICK_TEXT, target = it, source = input)
        }
        Regex("""^(?:توی|داخل|در)\s*(?:کادر|فیلد|قسمت)?\s*(.+?)\s+(?:بنویس|تایپ کن)\s*[:：]?\s*(.+)$""").find(text)?.let {
            return Command(Operation.TYPE_TEXT, target = it.groupValues[1].trim(), payload = it.groupValues[2].trim(), source = input)
        }
        capture("""^(?:بنویس|تایپ کن)\s*[:：]?\s*(.+)$""")?.let {
            return Command(Operation.TYPE_TEXT, payload = it, source = input)
        }
        if (listOf("صفحه رو پایین ببر", "پایین برو", "اسکرول پایین", "برو پایین").any(text::contains))
            return Command(Operation.SCROLL_DOWN, source = input)
        if (listOf("صفحه رو بالا ببر", "بالا برو", "اسکرول بالا", "برو بالا").any(text::contains))
            return Command(Operation.SCROLL_UP, source = input)
        if (listOf("متن صفحه رو بخون", "صفحه رو بخون", "محتوای صفحه رو بخون").any(text::contains))
            return Command(Operation.READ_SCREEN, source = input)
        if (listOf("متن صفحه رو کپی کن", "متن صفحه را کپی کن", "از صفحه کپی بگیر").any(text::contains))
            return Command(Operation.COPY_SCREEN, source = input)
        if (listOf("برگرد عقب", "بازگشت", "دکمه برگشت").any(text::contains))
            return Command(Operation.BACK, source = input)
        if (listOf("برو صفحه اصلی", "هوم", "صفحه خانه").any(text::contains))
            return Command(Operation.HOME, source = input)
        capture("""^(?:صبر کن|منتظر بمون)\s*(\d{1,2})\s*(?:ثانیه)?$""")?.toIntOrNull()
            ?.takeIf { it in 1..10 }?.let {
                return Command(Operation.WAIT, payload = it.toString(), source = input)
            }
        return null
    }

    fun safety(input: String, command: Command? = parse(input)): Safety {
        when (PersianCommandGuard.evaluate(input)) {
            PersianCommandGuard.Decision.NEGATED -> return Safety.BLOCK_NEGATED
            PersianCommandGuard.Decision.CONDITIONAL -> return Safety.BLOCK_CONDITIONAL
            PersianCommandGuard.Decision.AMBIGUOUS -> return Safety.ASK_CLARIFICATION
            PersianCommandGuard.Decision.ALLOW -> Unit
        }
        val normalized = PersianCommandEngine.normalize(input)
        val sensitive = listOf(
            "تماس بگیر", "زنگ بزن", "پیامک بفرست", "پیامک بده", "پیام بفرست",
            "حذف کن", "پاک کن", "پرداخت کن", "خرید کن", "رمز", "گذرواژه"
        ).any(normalized::contains) || command?.target?.let { target ->
            listOf("حذف", "پاک کردن", "پرداخت", "خرید", "ارسال", "تأیید", "تایید", "رمز", "گذرواژه")
                .any(target::contains)
        } == true
        if (sensitive) return Safety.REQUIRE_CONFIRMATION
        return if (command == null) Safety.ASK_CLARIFICATION else Safety.ALLOW
    }
}
