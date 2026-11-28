package space.breixopd.atn.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsFilterTest {

    private val client = NewsClient()

    @Test
    fun rejectsDeathAndViolenceHeadlines() {
        assertFalse(client.isEligible("Two Italians killed in an Iranian airstrike"))
        assertFalse(client.isEligible("Police search for gunman after shooting"))
        assertFalse(client.isEligible("Storm leaves three dead and thousands without power"))
        assertFalse(client.isEligible("Lawmaker accused of sexual abuse"))
        assertFalse(client.isEligible("Wildfire victims demand answers"))
    }

    @Test
    fun keepsOrdinaryPoliticalAndLocalNews() {
        assertTrue(client.isEligible("Council approves $4 million traffic study"))
        assertTrue(client.isEligible("Trump uses Thanksgiving message to lash out at foes"))
        assertTrue(client.isEligible("China and US trading partners hit back at tariff plans"))
        assertTrue(client.isEligible("Quarter of Thanksgiving hosts set a no-politics rule"))
        assertTrue(client.isEligible("Texas band raises $350,000 to stay for delayed parade"))
    }
}
