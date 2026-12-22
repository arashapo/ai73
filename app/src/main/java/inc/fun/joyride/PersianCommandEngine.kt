package inc.`fun`.joyride

/**
 * Lightweight, offline Persian colloquial-language normalizer.
 *
 * It does not pretend to understand arbitrary language. It maps common spoken
 * variants to the canonical phrases already handled by MainActivity, preserving
 * names, message bodies and other user-provided text as much as possible.
 */
internal object PersianCommandEngine {
    private val characterMap = mapOf(
        'ي' to 'ی', 'ى' to 'ی', 'ك' to 'ک', 'ۀ' to 'ه', 'ة' to 'ه',
        'ؤ' to 'و', 'أ' to 'ا', 'إ' to 'ا'
    )

    private val phraseAliases: List<Pair<String, String>> = listOf(
        // Calls: natural, polite and colloquial ways to request a call.
        "یه تماس با" to "تماس بگیر با",
        "یک تماس با" to "تماس بگیر با",
        "یه زنگ به" to "زنگ بزن به",
        "یک زنگ به" to "زنگ بزن به",
        "بهش زنگ بزن" to "زنگ بزن",
        "بهش زنگش بزن" to "زنگ بزن",
        "زنگش بزن" to "زنگ بزن",
        "زنگ بزن بهش" to "زنگ بزن",
        "بهش تلفن بزن" to "تلفن بزن",
        "بهش تلفن کن" to "تلفن کن",
        "باهاش تماس بگیر" to "تماس بگیر",
        "با او تماس بگیر" to "تماس بگیر",
        "باهاش زنگ بزن" to "زنگ بزن",
        "باهاش حرف بزن" to "تماس بگیر",
        "باهاش صحبت کن" to "تماس بگیر",
        "میشه به" to "به",
        "میشه با" to "با",
        "میتونی به" to "به",
        "می تونی به" to "به",
        "میتونی با" to "با",
        "می تونی با" to "با",
        "لطفا با" to "با",
        "لطفاً با" to "با",
        "خواهشا با" to "با",
        "یه تماس برقرار کن" to "تماس برقرار کن",
        "تماس تلفنی بگیر" to "تماس بگیر",
        "تماس برقرار کن با" to "تماس بگیر با",
        "شماره رو شماره گیری کن" to "شماره گیری کن",
        "شماره را شماره گیری کن" to "شماره گیری کن",
        "به این شماره زنگ بزن" to "به این شماره تماس بگیر",
        "با این شماره زنگ بزن" to "با این شماره تماس بگیر",

        // SMS: common everyday alternatives.
        "یه اس ام اس بده" to "پیامک بده",
        "یک اس ام اس بده" to "پیامک بده",
        "یه اس ام اس بفرست" to "پیامک بفرست",
        "یک اس ام اس بفرست" to "پیامک بفرست",
        "یه پیامک بده" to "پیامک بده",
        "یک پیامک بده" to "پیامک بده",
        "یه پیامک بفرست" to "پیامک بفرست",
        "یک پیامک بفرست" to "پیامک بفرست",
        "یه پیام براش بفرست" to "پیام بفرست",
        "یک پیام براش بفرست" to "پیام بفرست",
        "یه پیام بهش بده" to "پیام بده",
        "یک پیام بهش بده" to "پیام بده",
        "براش پیامک بزن" to "پیامک بفرست",
        "بهش پیامک کن" to "پیامک بفرست",
        "اس ام اس کن به" to "پیامک بفرست به",
        "یه متن براش بفرست" to "پیام بفرست",
        "متن پیام رو بفرست" to "پیامک بفرست",
        "پیام متنی ارسال کن" to "پیامک بفرست",
        "میشه براش پیام بفرستی" to "پیام بفرست",
        "میشه پیامک بفرستی" to "پیامک بفرست",
        "میتونی پیامک بدی" to "پیامک بده",
        "می تونی پیامک بدی" to "پیامک بده",
        "پیام بدم" to "پیام بده",
        "پیام بفرستم" to "پیام بفرست",
        "پیامک بزنم" to "پیامک بزن",
        "اس ام اس بزنم" to "اس ام اس بزن",
        "پیامک بفرستم" to "پیامک بفرست",

        // Volume: map informal and ASR variants to the current media-volume actions.
        "ولوم گوشی رو زیاد کن" to "صدا را زیاد کن",
        "ولوم گوشیو زیاد کن" to "صدا را زیاد کن",
        "ولو گوشی رو زیاد کن" to "صدا را زیاد کن",
        "ولو گوشیو زیاد کن" to "صدا را زیاد کن",
        "ولوم موبایل رو زیاد کن" to "صدا را زیاد کن",
        "ولوم موبایلو زیاد کن" to "صدا را زیاد کن",
        "ولوم گوشیمو زیاد کن" to "صدا را زیاد کن",
        "ولوم گوشی رو ببر بالا" to "صدا را زیاد کن",
        "ولوم گوشیو ببر بالا" to "صدا را زیاد کن",
        "صدا رو ببر بالا" to "صدا را زیاد کن",
        "صدای گوشی رو ببر بالا" to "صدا را زیاد کن",
        "صدای گوشیمو ببر بالا" to "صدا را زیاد کن",
        "صدای موبایلمو زیاد کن" to "صدا را زیاد کن",
        "صدای گوشی رو بلندتر کن" to "صدا را زیاد کن",
        "صدا رو زیادتر کن" to "صدا را زیاد کن",
        "صدا رو بلند کن" to "صدا را زیاد کن",
        "ولوم رو بکش بالا" to "صدا را زیاد کن",
        "صدای گوشی رو بیشتر کن" to "صدا را زیاد کن",
        "صداشو زیاد کن" to "صدا را زیاد کن",
        "صداشو ببر بالا" to "صدا را زیاد کن",
        "یه کم صدا رو زیاد کن" to "صدا را زیاد کن",
        "یکم صدا رو زیاد کن" to "صدا را زیاد کن",
        "ولوم گوشی رو کم کن" to "صدا را کم کن",
        "ولوم گوشیو کم کن" to "صدا را کم کن",
        "ولو گوشی رو کم کن" to "صدا را کم کن",
        "ولوم موبایل رو کم کن" to "صدا را کم کن",
        "ولوم گوشیمو کم کن" to "صدا را کم کن",
        "ولوم گوشی رو بیار پایین" to "صدا را کم کن",
        "صدا رو بیار پایین" to "صدا را کم کن",
        "صدای گوشی رو کم کن" to "صدا را کم کن",
        "صدای گوشیمو کم کن" to "صدا را کم کن",
        "صدای گوشی رو آروم کن" to "صدا را کم کن",
        "صدا رو کمترش کن" to "صدا را کم کن",
        "صدا رو آروم تر کن" to "صدا را کم کن",
        "ولوم رو بیار پایین" to "صدا را کم کن",
        "صداشو کم کن" to "صدا را کم کن",
        "یه کم صدا رو کم کن" to "صدا را کم کن",
        "صدا رو قطع کن" to "صدا را خاموش کن",
        "صدای گوشی رو قطع کن" to "صدا را خاموش کن",
        "گوشی رو بی صدا کن" to "صدا را خاموش کن",
        "گوشیو سایلنت کن" to "صدا را خاموش کن",

        // Opening apps and settings.
        "برو توی تنظیمات" to "تنظیمات را باز کن",
        "برو تو تنظیمات" to "تنظیمات را باز کن",
        "تنظیماتو بیار" to "تنظیمات را باز کن",
        "تنظیمات گوشی رو بیار" to "تنظیمات را باز کن",
        "وارد تنظیمات شو" to "تنظیمات را باز کن",
        "برو داخل تنظیمات" to "تنظیمات را باز کن",
        "وای فای رو بیار" to "وایفای را باز کن",
        "وای فای رو باز کن" to "وایفای را باز کن",
        "بلوتوث رو بیار" to "بلوتوث را باز کن",
        "بلوتوثو روشن کن" to "بلوتوث را روشن کن",
        "وای فای رو روشن کن" to "وایفای را روشن کن",
        "وایفای رو روشن کن" to "وایفای را روشن کن",
        "برو توی دوربین" to "دوربین را باز کن",
        "دوربینو باز کن" to "دوربین را باز کن",
        "گالری رو بیار" to "گالری را باز کن",
        "گالریو باز کن" to "گالری را باز کن",
        "برو توی گالری" to "گالری را باز کن",
        "برو توی مرورگر" to "مرورگر را باز کن",
        "مرورگر رو بیار" to "مرورگر را باز کن",
        "برنامه رو اجرا کن" to "برنامه را باز کن",
        "اپ رو اجرا کن" to "برنامه را باز کن",

        // Search and music.
        "یه سرچ بزن" to "جستجو کن",
        "یه چیزی سرچ کن" to "جستجو کن",
        "برام سرچ کن" to "جستجو کن",
        "تو اینترنت بگرد" to "جستجو کن",
        "توی اینترنت بگرد" to "جستجو کن",
        "دنبالش بگرد" to "جستجو کن",
        "پیداش کن" to "جستجو کن",
        "یه آهنگ بذار" to "آهنگ پخش کن",
        "آهنگ بذار" to "آهنگ پخش کن",
        "موزیک بذار" to "آهنگ پخش کن",
        "یه موزیک پخش کن" to "آهنگ پخش کن",
        "موسیقی پخش کن" to "آهنگ پخش کن",
        "آهنگ پخش کن برام" to "آهنگ پخش کن",

        // Common ASR spelling/colloquial forms.
        "گوشیو" to "گوشی را",
        "موبایلو" to "موبایل را",
        "تنظیماتو" to "تنظیمات را",
        "پیامکو" to "پیامک را",
        "وای فای" to "وایفای",
        "وای‌فای" to "وایفای",
        "بلوتوت" to "بلوتوث",
        "میخوام" to "می خواهم",
        "میخای" to "می خواهی",
        "میخوای" to "می خواهی",
        "میخام" to "می خواهم",
        "نمیتونم" to "نمی توانم",
        "نمیشه" to "نمی شود",
    ).sortedByDescending { it.first.length }

    // Compile aliases once; speech recognition may evaluate several hypotheses
    // for every utterance, so regex construction must not happen per command.
    private val compiledPhraseAliases = phraseAliases.map { (spoken, canonical) ->
        Regex(
            "(?<![\\p{L}\\p{N}])" + Regex.escape(spoken) + "(?![\\p{L}\\p{N}])"
        ) to canonical
    }

    fun normalize(input: String): String {
        var value = buildString(input.length) {
            input.trim().lowercase().forEach { ch ->
                append(characterMap[ch] ?: ch)
            }
        }
        value = value
            .replace('۰', '0').replace('۱', '1').replace('۲', '2')
            .replace('۳', '3').replace('۴', '4').replace('۵', '5')
            .replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9')
            .replace('٠', '0').replace('١', '1').replace('٢', '2')
            .replace('٣', '3').replace('٤', '4').replace('٥', '5')
            .replace('٦', '6').replace('٧', '7').replace('٨', '8').replace('٩', '9')
            .replace("ـ", "")
            .replace(Regex("[\\u200c\\u200f\\u202a-\\u202e]"), " ")
            .replace(Regex("[،؛]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        for ((pattern, canonical) in compiledPhraseAliases) {
            value = pattern.replace(value, canonical)
        }

        // Productive colloquial patterns cover arbitrary app names, not only
        // a hard-coded list of popular applications.
        val goInside = Regex("^برو\\s+(?:توی|تو|داخل)\\s+(.+)$")
        goInside.matchEntire(value)?.let { match ->
            val target = match.groupValues[1].trim()
            if (target.isNotBlank()) value = "$target را باز کن"
        }
        val openIt = Regex("^(.+?)\\s+(?:رو|را)\\s+(?:بازش کن|باز کن)$")
        openIt.matchEntire(value)?.let { match ->
            val target = match.groupValues[1].trim()
            if (target.isNotBlank()) value = "$target را باز کن"
        }
        val bringApp = Regex("^(.+?)\\s+رو\\s+بیار$")
        bringApp.matchEntire(value)?.let { match ->
            val target = match.groupValues[1].trim()
            if (target.isNotBlank() && target !in setOf("صدا", "ولوم", "صوت")) {
                value = "$target را باز کن"
            }
        }

        // Preserve the actual search topic in natural requests.
        val topicSearch = Regex("^(?:درباره|در مورد)\\s+(.+?)\\s+(?:سرچ کن|جستجو کن|بگرد)$")
        topicSearch.matchEntire(value)?.let { value = "${it.groupValues[1]} جستجو کن" }
        val googleSearch = Regex("^(?:توی گوگل|تو گوگل|در گوگل)\\s+(.+?)\\s+(?:پیدا کن|پیداش کن|بگرد)$")
        googleSearch.matchEntire(value)?.let { value = "${it.groupValues[1]} جستجو کن" }

        return value.replace(Regex("\\s+"), " ").trim()
    }
}
