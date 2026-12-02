package space.breixopd.atn.work

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyScriptRetryGuardTest {
    @Test fun initialPreRequestFailureMayRetry() {
        assertTrue(DailyScriptRetryGuard(0).canRetry)
    }

    @Test fun laterPreRequestFailureDoesNotRetry() {
        assertFalse(DailyScriptRetryGuard(1).canRetry)
    }

    @Test fun enteringScriptClientPermanentlyDisablesRetryForThisAttempt() {
        val guard = DailyScriptRetryGuard(0)
        guard.markScriptRequestStarted()
        assertTrue(guard.scriptRequestMayHaveStarted)
        assertFalse(guard.canRetry)
    }
}
