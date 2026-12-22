package inc.`fun`.joyride

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersianIntentRecognizerTest {
    @Test
    fun distinguishesOpeningSmsAppFromSendingMessage() {
        assertEquals(
            PersianIntentRecognizer.Intent.OPEN_APP,
            PersianIntentRecognizer.recognize("برنامه پیامک رو باز کن").intent
        )
        assertEquals(
            PersianIntentRecognizer.Intent.SEND_SMS,
            PersianIntentRecognizer.recognize("به علی پیامک بفرست").intent
        )
    }

    @Test
    fun identifiesCallAndExtractsContactRole() {
        val result = PersianIntentRecognizer.recognize("به علی زنگ بزن")
        assertEquals(PersianIntentRecognizer.Intent.CALL, result.intent)
        assertNotNull(result.frame)
        assertTrue(result.frame!!.target.contains("علی"))
    }

    @Test
    fun recognizesColloquialVolumeCommand() {
        assertEquals(
            PersianIntentRecognizer.Intent.VOLUME_UP,
            PersianIntentRecognizer.recognize("ولوم گوشی رو زیاد کن").intent
        )
    }

    @Test
    fun blocksNegatedAndConditionalActions() {
        assertEquals(
            PersianCommandGuard.Decision.NEGATED,
            PersianCommandGuard.evaluate("به علی زنگ نزن")
        )
        assertEquals(
            PersianCommandGuard.Decision.CONDITIONAL,
            PersianCommandGuard.evaluate("اگر اینترنت وصل شد، به علی زنگ بزن")
        )
    }


    @Test
    fun extractsAppRecipientAndVerbatimMessageBody() {
        val app = PersianIntentRecognizer.extractEntities("برنامه پیامک رو باز کن")
        assertEquals("پیامک", app.appName)

        val recipient = PersianIntentRecognizer.extractEntities("به علی پیامک بفرست")
        assertEquals("علی", recipient.contactName)

        val message = PersianIntentRecognizer.extractEntities("به علی پیامک بفرست، بگو سلام دنیا")
        assertEquals("سلام دنیا", message.messageBody)
    }


    @Test
    fun keepsPoliteRequestsExecutableButBlocksRealConditions() {
        assertEquals(
            PersianCommandGuard.Decision.ALLOW,
            PersianCommandGuard.evaluate("اگر میشه صدای گوشی رو زیاد کن")
        )
        assertEquals(
            PersianCommandGuard.Decision.ALLOW,
            PersianCommandGuard.evaluate("صدای گوشی رو زیاد کن لطفاً")
        )
        assertEquals(
            PersianCommandGuard.Decision.CONDITIONAL,
            PersianCommandGuard.evaluate("اگر اینترنت وصل شد به علی زنگ بزن")
        )
        assertEquals(
            PersianCommandGuard.Decision.CONDITIONAL,
            PersianCommandGuard.evaluate("اگر اینترنت وصل شد لطفاً به علی زنگ بزن")
        )
    }

    @Test
    fun detectsContradictoryDirectionsAndNegatedAppLaunch() {
        assertEquals(
            PersianCommandGuard.Decision.AMBIGUOUS,
            PersianCommandGuard.evaluate("صدای گوشی رو زیاد و کم کن")
        )
        assertEquals(
            PersianCommandGuard.Decision.NEGATED,
            PersianCommandGuard.evaluate("برنامه پیامک رو باز نکن")
        )
    }

    @Test
    fun extractsCallContactFromSemanticFrame() {
        val recognition = PersianIntentRecognizer.recognize("لطفاً به علی زنگ بزن")
        assertEquals(PersianIntentRecognizer.Intent.CALL, recognition.intent)
        assertEquals("علی", PersianIntentRecognizer.extractEntities("لطفاً به علی زنگ بزن").contactName)
    }

    @Test
    fun plansOrderedSettingsSequence() {
        val plan = PersianCommandPlanner.create("صدای گوشی رو زیاد کن و بعد نور صفحه رو کم کن")
        assertNotNull(plan)
        assertEquals(2, plan!!.steps.size)
        assertEquals(PersianIntentRecognizer.Intent.VOLUME_UP, plan.steps[0].intent)
        assertEquals(PersianIntentRecognizer.Intent.BRIGHTNESS_DOWN, plan.steps[1].intent)
    }
    @Test
    fun plansSettingsThenOpenMessagingAppAsFinalStep() {
        val plan = PersianCommandPlanner.create("صدای گوشی رو زیاد کن و بعد برنامه پیامک رو باز کن")
        assertNotNull(plan)
        assertEquals(2, plan!!.steps.size)
        assertEquals(PersianIntentRecognizer.Intent.VOLUME_UP, plan.steps[0].intent)
        assertEquals(PersianIntentRecognizer.Intent.OPEN_APP, plan.steps[1].intent)
    }

    @Test
    fun plansSettingsThenCallAsFinalStepWithConfirmationRequired() {
        val plan = PersianCommandPlanner.create("نور صفحه رو کم کن و بعد به علی زنگ بزن")
        assertNotNull(plan)
        assertEquals(PersianIntentRecognizer.Intent.BRIGHTNESS_DOWN, plan!!.steps[0].intent)
        assertEquals(PersianIntentRecognizer.Intent.CALL, plan.steps[1].intent)
    }

    @Test
    fun plansSettingsThenSmsAsFinalStep() {
        val plan = PersianCommandPlanner.create("صدای گوشی رو زیاد کن و بعد به علی پیامک بفرست بگو سلام")
        assertNotNull(plan)
        assertEquals(PersianIntentRecognizer.Intent.SEND_SMS, plan!!.steps.last().intent)
    }

    @Test
    fun rejectsSensitiveActionsBeforeLaterStepsAndUnsafeSequences() {
        assertEquals(
            null,
            PersianCommandPlanner.create("به علی زنگ بزن و بعد صدای گوشی رو زیاد کن")
        )
        assertEquals(
            null,
            PersianCommandPlanner.create("اگر اینترنت وصل شد به علی زنگ بزن و بعد صدای گوشی رو زیاد کن")
        )
        assertEquals(
            null,
            PersianCommandPlanner.create("صدای گوشی رو زیاد و کم کن و بعد برنامه پیامک رو باز کن")
        )
    }

}
