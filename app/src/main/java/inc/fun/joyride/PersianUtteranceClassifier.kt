package inc.`fun`.joyride

/** Separates genuine information questions from polite phone-control requests. */
internal object PersianUtteranceClassifier {
    private val questionStarts = listOf(
        "آیا ", "چرا ", "چگونه ", "چطور ", "چطوری ", "کجا ",
        "کی ", "چه کسی ", "چه چیزی ", "چی ", "چیه ", "چند ",
        "چه زمانی ", "چه وقت ", "برای چی ", "واسه چی "
    )
    private val actionSignals = listOf(
        "باز کن", "بازش کن", "روشن کن", "خاموش کن", "زیاد کن",
        "کم کن", "ببر بالا", "بیار پایین", "زنگ بزن", "تماس بگیر",
        "پیامک بفرست", "پیامک بده", "پخش کن", "اجرا کن", "جستجو کن"
    )
    private val politePrefixes = listOf(
        "میشه ", "می شه ", "میتونی ", "می تونی ", "می توانید ",
        "لطفا ", "لطفاً ", "خواهشا ", "خواهش می کنم "
    )

    fun isInformationalQuestion(input: String): Boolean {
        val text = input.trim().trimEnd('؟', '?', '.', '!', ' ')
        if (text.isBlank()) return false
        val politeRequest = (politePrefixes.any { text.startsWith(it) } || text.startsWith("آیا ")) &&
            (actionSignals.any { text.contains(it) } ||
             Regex("(?:رو|را)\\s+.{1,24}\\s+(?:کنی|بکنی|بزنی|بگیری|بدی|بفرستی)").containsMatchIn(text))
        if (politeRequest) return false
        if (questionStarts.any { text.startsWith(it) }) return true
        val hasQuestionMark = input.trimEnd().endsWith("؟") || input.trimEnd().endsWith("?")
        return hasQuestionMark && actionSignals.none { text.contains(it) }
    }
}
