package space.breixopd.atn.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import space.breixopd.atn.data.NewsItem
import java.io.StringReader
import java.net.URLEncoder
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

/**
 * Google News RSS is free and needs no key. We only take headlines, outlets and links;
 * the script model is instructed to add original commentary rather than copy articles.
 */
class NewsClient {

    suspend fun fetch(city: String, includeLocal: Boolean = true): List<NewsItem> =
        withContext(Dispatchers.IO) {
            val feeds = buildList {
                add(TOP_STORIES)
                if (includeLocal && city.isNotBlank()) {
                    add(localFeed(city))
                }
            }

            val items = feeds.flatMap { url ->
                runCatching { fetchFeed(url) }.getOrDefault(emptyList())
            }
            items
                .filter { isEligible(it.title) }
                .distinctBy { it.title.lowercase() }
                .take(12)
        }

    /**
     * Keep death, violence, abuse and disaster headlines out of the brief entirely.
     * The prompt also tells the model to skip them, but the cheapest guardrail is not
     * handing them over in the first place.
     */
    internal fun isEligible(title: String): Boolean = !HARD_STOP.containsMatchIn(title)

    private fun fetchFeed(url: String): List<NewsItem> {
        val request = getRequest(url, accept = "application/rss+xml, application/xml, text/xml")
        val xml = atnHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("News feed returned HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
        if (xml.isBlank()) return emptyList()

        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }
            runCatching {
                setFeature("http://xml.org/sax/features/external-general-entities", false)
            }
        }
        val document = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val nodes = document.getElementsByTagName("item")
        val items = ArrayList<NewsItem>(nodes.length)
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as? Element ?: continue
            val rawTitle = element.childText("title").trim()
            val link = element.childText("link").trim()
            val outlet = element.childText("source").trim()
            if (rawTitle.isBlank() || link.isBlank()) continue

            val title = cleanTitle(rawTitle, outlet)
            items += NewsItem(
                title = title,
                outlet = outlet.ifBlank { "Google News" },
                url = link,
                publishedAt = element.childText("pubDate").trim().ifBlank { null },
                summary = "",
            )
        }
        return items
    }

    private fun cleanTitle(title: String, outlet: String): String {
        if (outlet.isNotBlank() && title.endsWith(" - $outlet")) {
            return title.removeSuffix(" - $outlet").trim()
        }
        return title
    }

    private fun localFeed(city: String): String {
        val query = URLEncoder.encode("\"$city\" when:7d", "UTF-8")
        return "https://news.google.com/rss/search?q=$query&hl=en-US&gl=US&ceid=US:en"
    }

    private fun Element.childText(tag: String): String {
        val nodes = getElementsByTagName(tag)
        if (nodes.length == 0) return ""
        return nodes.item(0)?.textContent.orEmpty()
    }

    private companion object {
        const val TOP_STORIES = "https://news.google.com/rss?hl=en-US&gl=US&ceid=US:en"

        val HARD_STOP = Regex(
            "\\b(" +
                "kill(ed|ing|s|er|ers)?|dead|death(s)?|dies|died|dying|fatal(ity|ities)?|" +
                "shoot(ing|ings|er|ers)?|shot|stab(bed|bing|s)?|murder(s|ed|ing)?|homicide(s)?|" +
                "assault(s|ed|ing)?|rape(d|s)?|sexual abuse|child abuse|" +
                "airstrike(s)?|missile(s)?|bomb(ing|ings|ed)?|explosion(s)?|hostage(s)?|" +
                "massacre(s)?|genocide|terrorist(s)?|terrorism|" +
                "suicide(s)?|overdose(s)?|kidnap(ped|ping|s)?|abduct(ed|ion|ions)?|" +
                "victim(s)?|casualt(y|ies)|funeral(s)?|grieving" +
                ")\\b",
            RegexOption.IGNORE_CASE,
        )
    }
}
