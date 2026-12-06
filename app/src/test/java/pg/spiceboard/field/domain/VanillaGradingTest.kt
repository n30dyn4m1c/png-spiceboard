package pg.spiceboard.field.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VanillaGradingTest {
    private fun s(len: Double?, m: Double?, c: BeanColour?, mould: Boolean = false, split: Double? = null) =
        VanillaGrading.suggest(len, m, c, mould, split)

    @Test fun topBeansAreA() = assertEquals(QualityGrade.A, s(17.0, 32.0, BeanColour.DARK_BROWN_BLACK))
    @Test fun brownBeansAreB() = assertEquals(QualityGrade.B, s(15.0, 30.0, BeanColour.BROWN))
    @Test fun manySplitsDropFromA() = assertEquals(QualityGrade.B, s(17.0, 32.0, BeanColour.DARK_BROWN_BLACK, split = 20.0))
    @Test fun shortBeansAreC() = assertEquals(QualityGrade.C, s(12.0, 30.0, BeanColour.REDDISH_BROWN))
    @Test fun overDriedIsD() = assertEquals(QualityGrade.D, s(17.0, 15.0, BeanColour.DARK_BROWN_BLACK))
    @Test fun patchyIsD() = assertEquals(QualityGrade.D, s(17.0, 30.0, BeanColour.LIGHT_OR_PATCHY))
    @Test fun mouldIsReject() = assertEquals(QualityGrade.REJECT, s(null, null, null, mould = true))
    @Test fun greenIsReject() = assertEquals(QualityGrade.REJECT, s(17.0, 30.0, BeanColour.GREEN_UNCURED))
    @Test fun wetIsReject() = assertEquals(QualityGrade.REJECT, s(17.0, 45.0, BeanColour.DARK_BROWN_BLACK))
    @Test fun missingDataGivesNoSuggestion() = assertNull(s(17.0, null, BeanColour.BROWN))
}
