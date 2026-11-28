package space.breixopd.atn.net

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

internal const val ATN_USER_AGENT =
    "ATNRadio/0.1 (Android; +https://git.breixopd.space/brei-bcb22a9e/atn-radio)"

internal const val BROWSER_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 6) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

internal val atnHttp: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(45, TimeUnit.SECONDS)
    .callTimeout(75, TimeUnit.SECONDS)
    .retryOnConnectionFailure(true)
    .build()

internal fun getRequest(
    url: String,
    accept: String = "*/*",
    userAgent: String = ATN_USER_AGENT,
): Request =
    Request.Builder()
        .url(url)
        .header("User-Agent", userAgent)
        .header("Accept", accept)
        .build()
