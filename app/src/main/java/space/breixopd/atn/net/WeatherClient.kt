package space.breixopd.atn.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import space.breixopd.atn.data.WeatherReport
import space.breixopd.atn.data.LocalArea
import java.net.URLEncoder
import kotlin.math.roundToInt

class WeatherClient {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetch(city: String): WeatherReport? = withContext(Dispatchers.IO) {
        val place = geocode(city) ?: return@withContext null
        forecast(place)
    }

    internal suspend fun fetch(location: LocalArea): WeatherReport? = withContext(Dispatchers.IO) {
        forecast(GeoPlace(location.latitude, location.longitude, location.locality ?: "your current area"))
    }

    private fun forecast(place: GeoPlace): WeatherReport? {
        val url = buildString {
            append("https://api.open-meteo.com/v1/forecast?latitude=")
            append(place.latitude)
            append("&longitude=")
            append(place.longitude)
            append("&current=temperature_2m,weather_code")
            append("&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max")
            append("&temperature_unit=fahrenheit&timezone=auto&forecast_days=1")
        }
        val body = fetchText(url)
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return null
        val current = root["current"]?.jsonObject ?: return null
        val daily = root["daily"]?.jsonObject

        val temperature = current["temperature_2m"]?.jsonPrimitive?.doubleOrNull
            ?.roundToInt() ?: return null
        val code = current["weather_code"]?.jsonPrimitive?.intOrNull ?: 0
        val high = daily?.get("temperature_2m_max")?.jsonArray?.firstOrNull()
            ?.jsonPrimitive?.doubleOrNull?.roundToInt() ?: temperature
        val low = daily?.get("temperature_2m_min")?.jsonArray?.firstOrNull()
            ?.jsonPrimitive?.doubleOrNull?.roundToInt() ?: temperature
        val precipitation = daily?.get("precipitation_probability_max")?.jsonArray?.firstOrNull()
            ?.jsonPrimitive?.intOrNull ?: 0

        return WeatherReport(
            place = place.displayName,
            temperatureF = temperature,
            condition = describe(code),
            highF = high,
            lowF = low,
            precipitationChance = precipitation,
        )
    }

    private fun geocode(city: String): GeoPlace? {
        if (city.isBlank()) return null
        val candidates = listOf(
            city.trim(),
            city.substringBefore(',').trim(),
        ).filter { it.isNotBlank() }.distinct()

        for (candidate in candidates) {
            val place = geocodeOnce(candidate)
            if (place != null) return place
        }
        return null
    }

    private fun geocodeOnce(city: String): GeoPlace? {
        val query = URLEncoder.encode(city, "UTF-8")
        val body = fetchText(
            "https://geocoding-api.open-meteo.com/v1/search?name=$query&count=1&language=en&format=json",
        )
        val result = runCatching {
            json.parseToJsonElement(body)
                .jsonObject["results"]
                ?.jsonArray
                ?.firstOrNull()
                ?.jsonObject
        }.getOrNull() ?: return null

        val latitude = result["latitude"]?.jsonPrimitive?.doubleOrNull ?: return null
        val longitude = result["longitude"]?.jsonPrimitive?.doubleOrNull ?: return null
        val name = result["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val admin = result["admin1"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val country = result["country_code"]?.jsonPrimitive?.contentOrNull.orEmpty()

        val display = when {
            name.isBlank() -> city
            admin.isNotBlank() && !admin.equals(name, ignoreCase = true) -> "$name, $admin"
            country.isNotBlank() && country != "US" -> "$name, $country"
            else -> name
        }
        return GeoPlace(latitude, longitude, display)
    }

    private fun fetchText(url: String): String {
        val request = getRequest(url, accept = "application/json")
        return atnHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Weather service returned HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
    }

    private fun describe(code: Int): String = when (code) {
        0 -> "clear"
        1 -> "mainly clear"
        2 -> "partly cloudy"
        3 -> "overcast"
        45, 48 -> "foggy"
        51, 53, 55 -> "drizzling"
        56, 57 -> "freezing drizzle"
        61 -> "light rain"
        63 -> "rain"
        65 -> "heavy rain"
        66, 67 -> "freezing rain"
        71 -> "light snow"
        73 -> "snow"
        75 -> "heavy snow"
        77 -> "snow grains"
        80, 81 -> "rain showers"
        82 -> "violent rain showers"
        85, 86 -> "snow showers"
        95 -> "thunderstorms"
        96, 99 -> "thunderstorms with hail"
        else -> "unsettled"
    }

    private data class GeoPlace(
        val latitude: Double,
        val longitude: Double,
        val displayName: String,
    )
}
