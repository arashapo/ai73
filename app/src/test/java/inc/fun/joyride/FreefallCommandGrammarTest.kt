package inc.`fun`.joyride

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FreefallCommandGrammarTest {
    @Test fun parsesExplicitScreenActions() {
        assertEquals(FreefallCommandGrammar.Operation.CLICK_TEXT, FreefallCommandGrammar.parse("روی جستجو کلیک کن")?.operation)
        assertEquals(FreefallCommandGrammar.Operation.TYPE_TEXT, FreefallCommandGrammar.parse("تایپ کن سلام دنیا")?.operation)
        assertEquals(FreefallCommandGrammar.Operation.SCROLL_DOWN, FreefallCommandGrammar.parse("صفحه رو پایین ببر")?.operation)
        assertEquals(FreefallCommandGrammar.Operation.BACK, FreefallCommandGrammar.parse("برگرد عقب")?.operation)
    }

    @Test fun splitsOrderedCommandsWithoutSplittingOrdinaryText() {
        val parts = FreefallCommandGrammar.splitSequence("صفحه رو پایین ببر و بعد برنامه پیامک رو باز کن")
        assertEquals(2, parts.size)
        assertEquals("صفحه رو پایین ببر", parts[0])
    }

    @Test fun sensitiveActionsRequireConfirmation() {
        assertEquals(FreefallCommandGrammar.Safety.REQUIRE_CONFIRMATION,
            FreefallCommandGrammar.safety("به علی زنگ بزن"))
        assertEquals(FreefallCommandGrammar.Safety.BLOCK_NEGATED,
            FreefallCommandGrammar.safety("به علی زنگ نزن"))
        assertEquals(FreefallCommandGrammar.Safety.BLOCK_CONDITIONAL,
            FreefallCommandGrammar.safety("اگر اینترنت وصل شد به علی زنگ بزن"))
    }

    @Test fun sensitiveButtonTargetsAreNotAutomaticallyClicked() {
        val command = FreefallCommandGrammar.parse("روی حذف کلیک کن")
        assertNotNull(command)
        assertEquals(FreefallCommandGrammar.Safety.REQUIRE_CONFIRMATION,
            FreefallCommandGrammar.safety("روی حذف کلیک کن", command))
    }

    @Test fun unsupportedCommandsDoNotBecomeExecutable() {
        assertNull(FreefallCommandGrammar.parse("هر کاری خواستی انجام بده"))
        assertNotNull(FreefallCommandGrammar.parse("برنامه پیامک رو باز کن"))
    }
}
