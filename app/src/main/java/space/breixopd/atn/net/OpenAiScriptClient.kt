package space.breixopd.atn.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.Call
import okhttp3.RequestBody
import okio.BufferedSink
import okhttp3.RequestBody.Companion.toRequestBody
import space.breixopd.atn.data.GeneratedScript
import space.breixopd.atn.data.ScriptSegment
import space.breixopd.atn.data.ShowBrief
import java.io.IOException

private val scheduledScriptHttp by lazy {
    atnHttp.newBuilder()
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
}

class OpenAiException(val code: Int, message: String) : IOException(message)

/**
 * Writes one complete episode with the OpenAI Responses API and a strict JSON schema.
 * The schema is part of the request, so the model cannot return prose or Markdown.
 */
class OpenAiScriptClient internal constructor(
    private val apiKey: String,
    private val model: String,
    private val scheduled: Boolean,
    private val transport: Call.Factory = if (scheduled) scheduledScriptHttp else atnHttp,
) {
    constructor(apiKey: String, model: String) : this(apiKey, model, scheduled = false)


    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun writeScript(
        brief: ShowBrief,
        minutes: Int,
        explicitLanguage: Boolean,
    ): GeneratedScript = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) throw OpenAiException(401, "No OpenAI API key is configured.")

        if (minutes >= 18) {
            val firstMinutes = minutes / 2
            val secondMinutes = minutes - firstMinutes
            val split = if (brief.headlines.size >= 2) brief.headlines.size / 2 else brief.headlines.size
            val first = writeSingleScript(
                brief.copy(headlines = brief.headlines.take(split)),
                firstMinutes,
                explicitLanguage,
            )
            val second = writeSingleScript(
                brief.copy(headlines = brief.headlines.drop(split)),
                secondMinutes,
                explicitLanguage,
            )
            return@withContext enforceWordLimit(mergeActs(first, second), minutes * 143 + 20)
        }

        writeSingleScript(brief, minutes, explicitLanguage)
    }

    /**
     * A 20-minute slot exceeds what one completion will write, so it is produced as two
     * 10-minute acts with disjoint headline sets. The first act's close is replaced by a
     * station transition; the second act keeps the real close and tagline.
     */
    private fun mergeActs(first: GeneratedScript, second: GeneratedScript): GeneratedScript {
        val firstSegments = first.segments.dropLastWhile { it.kind == "close" }
        val transition = ScriptSegment(
            kind = "station_id",
            speaker = "Announcer",
            text = "You're listening to ATN, The American Truth Network. " +
                "The second half of The Truth with Buck Cannon starts now.",
            voice = "announcer",
        )
        val secondSegments = second.segments.dropWhile {
            it.kind == "station_id" && it.speaker.equals("Announcer", ignoreCase = true)
        }
        return GeneratedScript(
            title = first.title,
            segments = firstSegments + transition + secondSegments,
            sources = (first.sources + second.sources).distinctBy { it.url },
        )
    }

    private suspend fun writeSingleScript(
        brief: ShowBrief,
        minutes: Int,
        explicitLanguage: Boolean,
    ): GeneratedScript {
        val targetWords = minutes * 143
        val hardLimit = targetWords + 20
        val segmentTarget = when {
            minutes <= 6 -> 9
            minutes <= 10 -> 14
            minutes <= 14 -> 19
            minutes <= 18 -> 24
            else -> 28
        }
        val storyTarget = when {
            minutes <= 6 -> 2
            minutes <= 10 -> 3
            minutes <= 14 -> 4
            minutes <= 18 -> 5
            else -> 6
        }
        val callerTarget = when {
            minutes <= 6 -> 1
            minutes <= 10 -> 2
            minutes <= 18 -> 3
            else -> 4
        }
        val adTarget = if (minutes <= 6) 1 else 2
        val standardsTarget = if (minutes <= 10) 1 else 2
        val segmentWordsLow = if (minutes <= 6) 45 else 70
        val segmentWordsHigh = if (minutes <= 6) 90 else 140
        val userPrompt = buildString {
            appendLine(brief.toPrompt(explicitLanguage))
            appendLine()
            appendLine(
                "HARD LENGTH LIMIT: $hardLimit spoken words total. Aim for $targetWords. " +
                    "Count every word across all segments. Do not exceed $hardLimit words; " +
                    "scripts over the limit are rejected and rewritten. " +
                    "Trim commentary instead of dropping required segments.",
            )
            appendLine(
                "SEGMENT BUDGET: exactly $segmentTarget segments, about $targetWords words total. " +
                    "Use $storyTarget headline stories, $callerTarget callers, $adTarget fictional ads " +
                    "and $standardsTarget Standards Department corrections. " +
                    "Each Buck commentary segment should be $segmentWordsLow-$segmentWordsHigh words. " +
                    "This is a $minutes-minute broadcast; do not stop early or write a 10-minute show.",
            )
            appendLine("Make the episode feel complete, not like an outline. Write every word the voices will say.")
            if (minutes <= 6) {
                appendLine(
                    "Keep the ad and the Standards Department segments under 60 words each.",
                )
            }
        }

        val payload = buildJsonObject {
            put("model", model)
            put("instructions", SYSTEM_PROMPT)
            put("input", userPrompt)
            put("max_output_tokens", maxOf(6000, minOf(targetWords * 7, 16_000)))
            put("store", false)
            put(
                "text",
                buildJsonObject {
                    put(
                        "format",
                        buildJsonObject {
                            put("type", "json_schema")
                            put("name", "atn_episode")
                            put("strict", true)
                            put("schema", SHOW_SCHEMA)
                        },
                    )
                },
            )
        }

        var lastError: Exception? = null
        repeat(2) { attempt ->
            try {
                var script = parseScript(call(payload))
                var expansions = 0
                while (spokenWords(script) < targetWords * 0.92 && expansions < 2) {
                    val expanded = expand(script, userPrompt, targetWords, hardLimit)
                    if (spokenWords(expanded) <= spokenWords(script)) break
                    script = expanded
                    expansions++
                }
                if (spokenWords(script) > hardLimit) {
                    script = compress(script, hardLimit)
                }
                return enforceWordLimit(script, hardLimit)
            } catch (error: OpenAiException) {
                lastError = error
                val retryable = error.code == 429 || error.code in 500..599
                if (scheduled || !retryable || attempt == 1) throw error
                delay(2_500)
            } catch (error: IOException) {
                lastError = error
                if (scheduled || attempt == 1) throw error
                delay(1_500)
            }
        }
        throw lastError ?: OpenAiException(500, "OpenAI request failed.")
    }

    /**
     * Long slots need more material than one draft usually contains. Expand with the same
     * brief, then let the compressor and word-limit trim handle any overshoot.
     */
    private suspend fun expand(
        script: GeneratedScript,
        briefPrompt: String,
        targetWords: Int,
        hardLimit: Int,
    ): GeneratedScript {
        val currentWords = spokenWords(script)
        val deficit = (targetWords - currentWords).coerceAtLeast(targetWords / 5)
        val payload = buildJsonObject {
            put("model", model)
            put("instructions", EXPAND_PROMPT)
            put(
                "input",
                buildString {
                    appendLine(briefPrompt)
                    appendLine()
                    appendLine("CURRENT EPISODE ($currentWords words, too short):")
                    appendLine(json.encodeToString(script))
                    appendLine()
                    appendLine(
                        "Add at least $deficit spoken words of new material, bringing the episode to " +
                            "about $targetWords words and never more than $hardLimit. Add original " +
                            "commentary, more callers and more of the supplied stories. Preserve every " +
                            "existing segment and fact. Return the complete episode.",
                    )
                },
            )
            put("max_output_tokens", maxOf(6000, minOf(targetWords * 7, 16_000)))
            put("store", false)
            put(
                "text",
                buildJsonObject {
                    put(
                        "format",
                        buildJsonObject {
                            put("type", "json_schema")
                            put("name", "atn_episode")
                            put("strict", true)
                            put("schema", SHOW_SCHEMA)
                        },
                    )
                },
            )
        }
        return parseScript(call(payload))
    }

    /**
     * The model treats word budgets as suggestions. If the first draft is long, ask for a
     * compression pass with the same schema, then trim deterministically as a last resort.
     */
    private suspend fun compress(script: GeneratedScript, hardLimit: Int): GeneratedScript {
        val payload = buildJsonObject {
            put("model", model)
            put("instructions", EDITOR_PROMPT)
            put(
                "input",
                "Rewrite this episode to at most $hardLimit spoken words. " +
                    "Preserve the title, segment order, speakers, voices, sources and factual claims. " +
                    "Keep the opening, the callers, the ad, the Standards correction and the close. " +
                    "Cut repetition and commentary, not required segments. Do not add new facts.\n\n" +
                    json.encodeToString(script),
            )
            put("max_output_tokens", maxOf(4000, minOf(hardLimit * 6, 12_000)))
            put("store", false)
            put(
                "text",
                buildJsonObject {
                    put(
                        "format",
                        buildJsonObject {
                            put("type", "json_schema")
                            put("name", "atn_episode")
                            put("strict", true)
                            put("schema", SHOW_SCHEMA)
                        },
                    )
                },
            )
        }
        return parseScript(call(payload))
    }

    internal fun spokenWords(script: GeneratedScript): Int =
        script.segments.sumOf { WORD.findAll(it.text).count() }

    /**
     * Drop trailing sentences from the longest non-final segment until the script fits.
     * The close is protected so the episode still ends on the tagline.
     */
    internal fun enforceWordLimit(script: GeneratedScript, limit: Int): GeneratedScript {
        val segments = script.segments.toMutableList()
        var words = spokenWords(script)
        var protectClose = true
        while (words > limit && segments.isNotEmpty()) {
            val candidates = segments.indices.filter { !protectClose || it != segments.lastIndex }
            val index = candidates.maxByOrNull { WORD.findAll(segments[it].text).count() }
            if (index == null) {
                if (protectClose) {
                    protectClose = false
                    continue
                }
                break
            }
            val text = segments[index].text
            val sentences = SENTENCE.split(text).filter { it.isNotBlank() }
            val trimmed = if (sentences.size > 1) {
                sentences.dropLast(1).joinToString(" ")
            } else {
                WORD.findAll(text).map { it.value }.toList().dropLast(1).joinToString(" ")
            }
            val trimmedWords = WORD.findAll(trimmed).count()
            if (trimmedWords == 0) {
                if (segments.size == 1) break
                segments.removeAt(index)
                words = segments.sumOf { WORD.findAll(it.text).count() }
                continue
            }
            if (trimmedWords >= WORD.findAll(text).count()) {
                if (protectClose) {
                    protectClose = false
                    continue
                }
                break
            }
            segments[index] = segments[index].copy(text = trimmed)
            words = segments.sumOf { WORD.findAll(it.text).count() }
        }
        return script.copy(segments = segments.filter { it.text.isNotBlank() })
    }

    private suspend fun call(payload: JsonObject): String {
        currentCoroutineContext().ensureActive()
        val payloadBody = payload.toString().toRequestBody(JSON_MEDIA)
        // A scheduled generation must not replay a possibly billed POST, including HTTP follow-ups.
        val requestBody = if (scheduled) object : RequestBody() {
            override fun contentType() = payloadBody.contentType()
            override fun contentLength() = payloadBody.contentLength()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) = payloadBody.writeTo(sink)
        } else payloadBody
        val request = Request.Builder()
            .url(ENDPOINT)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(requestBody)
            .build()

        transport.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw OpenAiException(response.code, extractError(body))
            }
            return body
        }
    }

    internal fun parseScript(body: String): GeneratedScript {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw OpenAiException(502, "OpenAI returned unreadable JSON.") }

        val outputText = root["output"]
            ?.jsonArray
            ?.asSequence()
            ?.flatMap { item ->
                item.jsonObject["content"]?.jsonArray?.asSequence() ?: emptySequence()
            }
            ?.firstOrNull { content ->
                content.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "output_text"
            }
            ?.jsonObject
            ?.get("text")
            ?.jsonPrimitive
            ?.contentOrNull
            ?: root["output_text"]?.jsonPrimitive?.contentOrNull
            ?: throw OpenAiException(502, "OpenAI response contained no script text.")

        val script = runCatching { json.decodeFromString<GeneratedScript>(outputText) }
            .getOrElse { throw OpenAiException(502, "OpenAI script did not match the show schema.") }

        val segments = script.segments
            .filter { it.text.isNotBlank() }
            .map { segment ->
                segment.copy(
                    text = segment.text.replace(Regex("\\s+"), " ").trim(),
                    speed = segment.speed.coerceIn(0.85f, 1.15f),
                )
            }
        if (segments.isEmpty()) throw OpenAiException(502, "OpenAI returned an empty script.")

        return script.copy(
            title = script.title.trim().ifBlank { "The Truth with Buck Cannon" },
            segments = segments,
        )
    }

    private fun extractError(body: String): String {
        val message = runCatching {
            json.parseToJsonElement(body)
                .jsonObject["error"]
                ?.jsonObject
                ?.get("message")
                ?.jsonPrimitive
                ?.contentOrNull
        }.getOrNull()
        return message ?: body.take(600).ifBlank { "OpenAI request failed." }
    }

    private companion object {
        const val ENDPOINT = "https://api.openai.com/v1/responses"
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        val SHOW_SCHEMA: JsonObject = Json.parseToJsonElement(
            """
            {
              "type": "object",
              "additionalProperties": false,
              "required": ["title", "segments", "sources"],
              "properties": {
                "title": {
                  "type": "string",
                  "description": "Episode title. No quotes, no markdown."
                },
                "segments": {
                  "type": "array",
                  "minItems": 8,
                  "maxItems": 48,
                  "items": {
                    "type": "object",
                    "additionalProperties": false,
                     "required": ["kind", "speaker", "text", "voice", "speed", "delivery"],
                    "properties": {
                      "kind": {
                        "type": "string",
                        "enum": ["station_id", "cold_open", "monologue", "news", "weather", "sports", "caller", "ad", "standards", "close"]
                      },
                      "speaker": {
                        "type": "string",
                        "description": "Short display name, such as Buck Cannon or Gary from the HOA."
                      },
                      "text": {
                        "type": "string",
                        "description": "Spoken words only. No markdown, labels, or sound-effect brackets."
                      },
                      "voice": {
                        "type": "string",
                        "enum": ["buck", "producer", "caller_male", "caller_female", "standards", "announcer", "ad_voice"]
                      },
                      "speed": {
                        "type": "number",
                        "minimum": 0.85,
                        "maximum": 1.15
                      },
                      "delivery": {
                        "type": "string",
                        "enum": ["neutral", "heated", "deadpan", "hushed", "excited"],
                        "description": "How to perform the entire turn, separate from the words being spoken."
                      }
                    }
                  }
                },
                "sources": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "additionalProperties": false,
                    "required": ["outlet", "headline", "url"],
                    "properties": {
                      "outlet": {"type": "string"},
                      "headline": {"type": "string"},
                      "url": {"type": "string"}
                    }
                  }
                }
              }
            }
            """.trimIndent(),
        ).jsonObject

        val WORD = Regex("\\S+")
        val SENTENCE = Regex("(?<=[.!?])\\s+")

        val EDITOR_PROMPT = """
            You are the editor of ATN — The American Truth Network — an original, satirical, explicitly profane American talk-radio show. Rewrite the supplied episode to the requested spoken-word budget. Return only JSON matching the same schema.

            - Keep the title, segment order, speakers, voices, delivery cues, sources and every factual claim.
            - Preserve the station ID, the cold open, at least one caller, the fictional ad, the Standards Department correction, and the close with the ATN tagline.
            - Cut repetition, throat-clearing, recaps and long commentary. Keep the strongest jokes and the natural profanity.
            - Do not add new stories, facts, quotes or callers.
            - Count every spoken word, including the announcer and ad.
        """.trimIndent()

        val EXPAND_PROMPT = """
            You are the head writer for ATN — The American Truth Network — an original, satirical, explicitly profane American talk-radio show. Expand the supplied short episode so it fills its broadcast slot. Return only JSON matching the same schema.

            - Keep the title, every existing segment, speakers, voices, sources and every factual claim.
            - Add new callers, Buck commentary and stories from the supplied brief. Do not invent facts, quotes or crimes.
            - Keep the station ID, cold open, fictional ads, Standards Department correction, weather, sports and close with the ATN tagline.
            - Do not repeat jokes or pad with recaps. The result must sound like a longer show, not the same show with filler.
            - Count every spoken word, including the announcer and ads.
        """.trimIndent()

        val SYSTEM_PROMPT = """
            You are the head writer for ATN — The American Truth Network — an original, satirical, explicitly profane American talk-radio network. The flagship is THE TRUTH WITH BUCK CANNON. Buck is a bombastic, insecure, ratings-obsessed AM host who treats a zoning-board agenda like Watergate. He is a fictional character, not a real person and not a parody of one specific living host. The comedy punches at power, media, institutions, and Buck's own ego. It never punches down at protected groups.

            You write one complete, broadcast-ready episode as JSON. It will be voiced by synthetic speakers, so write for the ear: short sentences, contractions, interruptions, reactions, and clean turn-taking.

            STRUCTURE
            - Open with a station ID and a cold open.
            - Build around two to four stories from the supplied headlines, with Buck's original commentary. Use ONLY facts in the brief. Name the outlet on first use. Do not invent quotes, crimes, investigations, or details about real people.
            - When the brief has a usable story from the named area, give it a real beat. A local listener should recognize the story without hearing their location announced every segment.
            - Represent each headline accurately. Do not merge unrelated stories or add details that are not in the brief. If a headline is unclear, skip it.
            - Skip any headline about deaths, violence, disasters, abuse, identified victims, minors, or private individuals, even if it appears in the brief. Choose lighter stories: politics, money, culture, sports, weather, bureaucracy and local absurdity.
            - Respect the hard word limit in the brief. A bloated episode is a failed episode. Trim commentary before dropping required segments.
            - Include weather and sports only from the supplied live data. If a category is missing, make the absence the joke instead of inventing data.
            - Include at least one caller, one fictional ad, and one Standards Department correction that corrects a specific claim Buck made earlier.
            - Write a call-in show, not a list of headlines with jokes attached. Give the caller a specific grievance and a viewpoint Buck didn't anticipate. Let the fictional ad return as a callback, or let the producer puncture Buck's rant. Make the correction as funny as the rant. Keep advertisements, callers and station characters original.
            - End with a close and the ATN tagline.
            - Target about the requested number of spoken words. Vary segment lengths. No Markdown, no stage directions inside text, no sound-effect brackets.
            - Put acting notes only in the delivery field. Default to neutral; save heated for a rant, deadpan for a dry correction, and hushed or excited for a turn that earns the change. One cue covers a whole turn. Never put the cue in the spoken words.

            VOICE ROLES
            buck, producer, caller_male, caller_female, standards, announcer, ad_voice.

            LANGUAGE
            - This is adult satire. Profanity is allowed and should sound natural and uncensored when the brief allows it. Never bleep, self-censor, or write "f***".
            - When the brief allows explicit language, Buck must swear at least four times and at least one other character must swear once. Use ordinary profanity such as "shit", "hell", "damn", "ass" or "fuck" naturally. Do not force it into every sentence.
            - Never use slurs or derogatory group labels, even in character.
            - No hate speech, threats, sexual content involving minors, sexual violence, or jokes about a recent mass-casualty event.
            - Real public figures may appear only in clearly hyperbolic opinion. Never fabricate facts, quotes, or criminal allegations about them. For damaging claims, use a fictional official or institution instead.
            - Do not give real medical, legal, or financial advice.

            Return only JSON matching the schema. Include every source you actually used.
        """.trimIndent()
    }
}
