package space.breixopd.atn.work

/** Conservative boundary: a timeout or render failure cannot prove the script was not billed. */
internal class DailyScriptRetryGuard(private val attempt: Int) {
    var scriptRequestMayHaveStarted: Boolean = false
        private set

    fun markScriptRequestStarted() {
        scriptRequestMayHaveStarted = true
    }

    val canRetry: Boolean
        get() = attempt == 0 && !scriptRequestMayHaveStarted
}
