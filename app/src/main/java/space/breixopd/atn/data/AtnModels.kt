package space.breixopd.atn.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GeneratedScript(
    val title: String,
    val segments: List<ScriptSegment>,
    val sources: List<ScriptSource> = emptyList(),
)

@Serializable
data class ScriptSegment(
    val kind: String,
    val speaker: String,
    val text: String,
    val voice: String,
    val speed: Float = 1.0f,
    val delivery: Delivery = Delivery.NEUTRAL,
)

@Serializable
enum class Delivery(private val pace: Float) {
    @SerialName("neutral") NEUTRAL(1f),
    @SerialName("heated") HEATED(1.06f),
    @SerialName("deadpan") DEADPAN(0.94f),
    @SerialName("hushed") HUSHED(0.9f),
    @SerialName("excited") EXCITED(1.09f);

    fun speed(base: Float): Float = (base * pace).coerceIn(0.8f, 1.22f)
}

@Serializable
data class ScriptSource(
    val outlet: String,
    val headline: String,
    val url: String,
)

data class NewsItem(
    val title: String,
    val outlet: String,
    val url: String,
    val publishedAt: String?,
    val summary: String,
)

data class WeatherReport(
    val place: String,
    val temperatureF: Int,
    val condition: String,
    val highF: Int,
    val lowF: Int,
    val precipitationChance: Int,
)

data class SportsResult(
    val league: String,
    val matchup: String,
    val status: String,
    val scoreLine: String,
)

data class ShowBrief(
    val generatedAt: String,
    val place: String,
    val weather: WeatherReport?,
    val scores: List<SportsResult>,
    val headlines: List<NewsItem>,
) {
    fun toPrompt(explicitLanguage: Boolean = true): String = buildString {
        appendLine("ATN SHOW BRIEF — $generatedAt")
        appendLine("LOCATION: $place")
        appendLine()
        appendLine("WEATHER:")
        if (weather == null) {
            appendLine("- No live weather available. Do not invent a forecast; keep the weather line generic.")
        } else {
            appendLine(
                "- In ${weather.place}: ${weather.temperatureF}°F and ${weather.condition}; high ${weather.highF}°F, " +
                    "low ${weather.lowF}°F, ${weather.precipitationChance}% chance of precipitation.",
            )
        }
        appendLine()
        appendLine("SCORES:")
        if (scores.isEmpty()) {
            appendLine("- No live scores available. Do not invent results; make the sports bit about the absence of scores.")
        } else {
            scores.forEach { score ->
                appendLine("- ${score.league}: ${score.matchup} — ${score.scoreLine} (${score.status})")
            }
        }
        appendLine()
        appendLine("HEADLINES (use only these facts; do not add outside claims):")
        if (headlines.isEmpty()) {
            appendLine("- No headlines available. Keep the news segment about the newsroom being out of news.")
        } else {
            headlines.forEachIndexed { index, item ->
                appendLine("${index + 1}. \"${item.title}\" — ${item.outlet} (${item.url})")
                if (item.summary.isNotBlank()) appendLine("   Extract: ${item.summary}")
            }
        }
        appendLine()
        if (explicitLanguage) {
            appendLine("The show is explicit adult satire. Profanity is allowed and should sound natural.")
        } else {
            appendLine("Keep the show PG-13: no profanity in this episode.")
        }
        appendLine("Never use slurs, sexual content involving minors, threats, or fabricated crimes/quotes about real people.")
        appendLine("Buck may be wrong. The Standards Department must correct at least one real-world claim.")
        appendLine("Return only JSON matching the provided schema. Include the sources you actually used.")
    }
}
