package space.breixopd.atn.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import space.breixopd.atn.data.SportsResult

/**
 * ESPN publishes public scoreboard JSON. No key, no scraping of article copy.
 */
class SportsClient {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetch(): List<SportsResult> = withContext(Dispatchers.IO) {
        val leagues = LEAGUES.flatMap { league ->
            runCatching { fetchLeague(league) }.getOrDefault(emptyList())
        }
        leagues
            .sortedWith(
                compareBy<SportsResult> {
                    when {
                        it.status == "Final" -> 0
                        it.status.contains("progress", ignoreCase = true) -> 1
                        else -> 2
                    }
                }.thenBy { it.league },
            )
            .take(6)
    }

    private fun fetchLeague(league: League): List<SportsResult> {
        val request = getRequest(
            league.url,
            accept = "application/json",
            userAgent = BROWSER_USER_AGENT,
        )
        val body = atnHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            response.body?.string().orEmpty()
        }
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return emptyList()
        val events = root["events"]?.jsonArray ?: return emptyList()

        return events.mapNotNull { element ->
            val event = element.jsonObject
            val competition = event["competitions"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: return@mapNotNull null
            val competitors = competition["competitors"]?.jsonArray ?: return@mapNotNull null
            val home = competitors.firstOrNull {
                it.jsonObject["homeAway"]?.jsonPrimitive?.contentOrNull == "home"
            }?.jsonObject ?: return@mapNotNull null
            val away = competitors.firstOrNull {
                it.jsonObject["homeAway"]?.jsonPrimitive?.contentOrNull == "away"
            }?.jsonObject ?: return@mapNotNull null

            val homeName = home["team"]?.jsonObject?.get("displayName")
                ?.jsonPrimitive?.contentOrNull ?: "Home"
            val awayName = away["team"]?.jsonObject?.get("displayName")
                ?.jsonPrimitive?.contentOrNull ?: "Away"
            val homeScore = home["score"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val awayScore = away["score"]?.jsonPrimitive?.contentOrNull.orEmpty()

            val status = competition["status"]?.jsonObject
            val type = status?.get("type")?.jsonObject
            val state = type?.get("state")?.jsonPrimitive?.contentOrNull.orEmpty()
            val detail = type?.get("shortDetail")?.jsonPrimitive?.contentOrNull
                ?: type?.get("detail")?.jsonPrimitive?.contentOrNull
                ?: status?.get("displayClock")?.jsonPrimitive?.contentOrNull
                ?: "Scheduled"

            val statusText = when (state) {
                "post" -> "Final"
                "in" -> detail
                else -> detail
            }
            val scoreLine = when {
                state == "pre" -> detail
                homeScore.isBlank() || awayScore.isBlank() -> detail
                else -> "$awayScore–$homeScore"
            }

            SportsResult(
                league = league.label,
                matchup = "$awayName at $homeName",
                status = statusText,
                scoreLine = scoreLine,
            )
        }
    }

    private data class League(val label: String, val url: String)

    private companion object {
        val LEAGUES = listOf(
            League(
                "NFL",
                "https://site.api.espn.com/apis/site/v2/sports/football/nfl/scoreboard",
            ),
            League(
                "College football",
                "https://site.api.espn.com/apis/site/v2/sports/football/college-football/scoreboard",
            ),
            League(
                "NBA",
                "https://site.api.espn.com/apis/site/v2/sports/basketball/nba/scoreboard",
            ),
            League(
                "NHL",
                "https://site.api.espn.com/apis/site/v2/sports/hockey/nhl/scoreboard",
            ),
            League(
                "MLB",
                "https://site.api.espn.com/apis/site/v2/sports/baseball/mlb/scoreboard",
            ),
        )
    }
}
