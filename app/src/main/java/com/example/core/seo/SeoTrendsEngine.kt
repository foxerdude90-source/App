package com.example.core.seo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Live Multi-Source SEO Keywords, Trending Topics & On-Page Audit Engine.
 *
 * Real public data feeds (zero mock data, zero API key required):
 * 1. Google Trends Daily Trending RSS (`trends.google.com/trending/rss?geo=XX`)
 * 2. Wikimedia REST Top Pageviews API (`wikimedia.org/api/rest_v1/metrics/pageviews/top/...`)
 * 3. Hacker News Firebase Top Stories (`hacker-news.firebaseio.com/v0/topstories.json`)
 * 4. Google Search Autocomplete Suggest (`suggestqueries.google.com/complete/search?client=firefox`)
 * 5. YouTube Search Autocomplete Suggest (`suggestqueries.google.com/complete/search?client=firefox&ds=yt`)
 * 6. DuckDuckGo Autocomplete Suggest (`duckduckgo.com/ac/?type=list`)
 * 7. Wikipedia OpenSearch Entity Suggest (`wikipedia.org/w/api.php?action=opensearch`)
 * 8. Direct HTML5 DOM On-Page SEO Inspector via Jsoup
 */
object SeoTrendsEngine {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val stopWords = setOf(
        "the", "and", "for", "with", "that", "this", "from", "your", "have", "are", "was",
        "were", "will", "what", "when", "where", "which", "about", "into", "over", "after",
        "more", "most", "some", "such", "than", "then", "them", "they", "their", "there",
        "here", "been", "being", "also", "just", "only", "very", "can", "could", "should",
        "would", "how", "why", "who", "all", "any", "not", "but", "out", "you", "our",
        "its", "has", "had", "does", "did", "now", "new", "one", "two", "get", "use",
    )

    private val informationalTokens = setOf(
        "how", "what", "why", "when", "where", "who", "guide", "tutorial", "meaning",
        "explained", "tips", "ideas", "examples", "learn", "steps", "definition", "facts",
        "history", "recipe", "difference", "does", "can", "is", "are", "wiki",
    )

    private val commercialTokens = setOf(
        "best", "top", "review", "reviews", "vs", "versus", "compare", "comparison",
        "alternative", "alternatives", "recommended", "ranking", "rated", "pros", "cons",
        "worth", "cheap", "budget", "premium", "brand", "list",
    )

    private val transactionalTokens = setOf(
        "buy", "price", "cost", "download", "free", "apk", "app", "tool", "online",
        "generator", "coupon", "discount", "deal", "order", "shop", "store", "subscription",
        "trial", "signup", "hire", "near", "sale", "converter", "maker", "editor",
    )

    private val navigationalTokens = setOf(
        "login", "sign", "official", "website", "portal", "dashboard", "youtube", "reddit",
        "github", "instagram", "tiktok", "spotify", "netflix", "amazon", "google", "twitter",
    )

    private val questionPrefixes = listOf(
        "how ", "what ", "why ", "when ", "where ", "who ", "which ", "can ", "is ", "are ", "does ", "do ",
    )

    suspend fun fetchLiveTrends(region: SeoRegion): List<TrendingTopicItem> = withContext(Dispatchers.IO) {
        coroutineScope {
            val googleDeferred = async { fetchGoogleTrendsRss(region) }
            val wikiDeferred = async { fetchWikipediaTopTrends(region) }
            val hnDeferred = async { fetchHackerNewsTrends() }

            val google = googleDeferred.await()
            val wiki = wikiDeferred.await()
            val hn = hnDeferred.await()

            val merged = LinkedHashMap<String, TrendingTopicItem>()
            (google + wiki + hn).forEach { item ->
                val key = item.title.lowercase(Locale.US).trim()
                if (key.isNotBlank() && !merged.containsKey(key)) {
                    merged[key] = item
                }
            }
            merged.values.toList()
        }
    }

    private fun fetchGoogleTrendsRss(region: SeoRegion): List<TrendingTopicItem> {
        val urls = listOf(
            "https://trends.google.com/trending/rss?geo=${region.code}",
            "https://trends.google.com/trends/trendingsearches/daily/rss?geo=${region.code}",
        )
        for (url in urls) {
            val body = httpGetString(url) ?: continue
            val parsed = parseGoogleTrendsRssXml(body)
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    /**
     * Pure deterministic parser for Google Trends Daily RSS XML (unit-tested).
     */
    fun parseGoogleTrendsRssXml(xml: String): List<TrendingTopicItem> {
        if (xml.isBlank()) return emptyList()
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val items = doc.select("item")
        val results = mutableListOf<TrendingTopicItem>()
        for (el in items) {
            val title = el.selectFirst("title")?.text()?.trim().orEmpty()
            if (title.isBlank()) continue
            val trafficRaw = el.selectFirst("ht|approx_traffic")?.text()?.trim()
                ?: el.selectFirst("approx_traffic")?.text()?.trim()
                ?: "Trending"
            val picture = el.selectFirst("ht|picture")?.text()?.trim()
                ?: el.selectFirst("picture")?.text()?.trim()
                ?: ""
            val pubDate = el.selectFirst("pubDate")?.text()?.trim().orEmpty()
            val newsItems = el.select("ht|news_item, news_item")
            val firstHeadline = newsItems.firstOrNull()?.let { ni ->
                ni.selectFirst("ht|news_item_title, news_item_title")?.text()?.trim().orEmpty()
            }.orEmpty()
            val firstNewsUrl = newsItems.firstOrNull()?.let { ni ->
                ni.selectFirst("ht|news_item_url, news_item_url")?.text()?.trim().orEmpty()
            }.orEmpty()
            val related = newsItems.mapNotNull { ni ->
                ni.selectFirst("ht|news_item_title, news_item_title")?.text()?.trim()?.takeIf { it.isNotBlank() }
            }.drop(1).take(3)

            results += TrendingTopicItem(
                title = title,
                source = "Google Trends",
                trafficLabel = trafficRaw,
                trafficNumeric = parseTrafficNumber(trafficRaw),
                newsHeadline = firstHeadline,
                newsUrl = firstNewsUrl,
                pictureUrl = picture,
                publishedLabel = pubDate.substringBeforeLast(" ").take(22),
                relatedQueries = related,
            )
        }
        return results
    }

    fun parseTrafficNumber(raw: String): Long {
        val cleaned = raw.uppercase(Locale.US).replace(",", "").replace("+", "").trim()
        val numMatch = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([KMB])?").find(cleaned) ?: return 0L
        val base = numMatch.groupValues[1].toDoubleOrNull() ?: return 0L
        val suffix = numMatch.groupValues[2]
        val mult = when (suffix) {
            "K" -> 1_000.0
            "M" -> 1_000_000.0
            "B" -> 1_000_000_000.0
            else -> 1.0
        }
        return (base * mult).toLong()
    }

    private fun fetchWikipediaTopTrends(region: SeoRegion): List<TrendingTopicItem> {
        val formatter = SimpleDateFormat("yyyy/MM/dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        // Wikimedia top pageviews lag 1-2 days in UTC
        for (daysAgo in 1..3) {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            cal.add(Calendar.DAY_OF_MONTH, -daysAgo)
            val datePath = formatter.format(cal.time)
            val url = "https://wikimedia.org/api/rest_v1/metrics/pageviews/top/${region.wikiProject}/all-access/$datePath"
            val body = httpGetString(url, extraHeaders = mapOf("Api-User-Agent" to "ClipperAndroidSeoTool/1.0"))
                ?: continue
            val parsed = parseWikipediaTopJson(body)
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    fun parseWikipediaTopJson(jsonText: String): List<TrendingTopicItem> {
        return runCatching {
            val root = JSONObject(jsonText)
            val items = root.optJSONArray("items") ?: return emptyList()
            if (items.length() == 0) return emptyList()
            val articles = items.getJSONObject(0).optJSONArray("articles") ?: return emptyList()
            val out = mutableListOf<TrendingTopicItem>()
            for (i in 0 until articles.length()) {
                val obj = articles.getJSONObject(i)
                val rawTitle = obj.optString("article", "")
                if (rawTitle.isBlank() ||
                    rawTitle.equals("Main_Page", ignoreCase = true) ||
                    rawTitle.startsWith("Special:", ignoreCase = true) ||
                    rawTitle.startsWith("Wikipedia:", ignoreCase = true) ||
                    rawTitle.startsWith("Portal:", ignoreCase = true) ||
                    rawTitle.startsWith("File:", ignoreCase = true) ||
                    rawTitle.contains(":Search", ignoreCase = true)
                ) continue
                val cleanTitle = rawTitle.replace('_', ' ')
                val views = obj.optLong("views", 0L)
                out += TrendingTopicItem(
                    title = cleanTitle,
                    source = "Wikipedia Top",
                    trafficLabel = "${formatCompactCount(views)} views/day",
                    trafficNumeric = views,
                    newsHeadline = "Top searched Wikipedia entity (#${obj.optInt("rank", i + 1)})",
                    newsUrl = "https://en.wikipedia.org/wiki/$rawTitle",
                )
                if (out.size >= 15) break
            }
            out
        }.getOrDefault(emptyList())
    }

    private suspend fun fetchHackerNewsTrends(): List<TrendingTopicItem> = coroutineScope {
        val idsJson = httpGetString("https://hacker-news.firebaseio.com/v0/topstories.json")
            ?: return@coroutineScope emptyList()
        val ids = runCatching {
            val arr = JSONArray(idsJson)
            (0 until min(10, arr.length())).map { arr.getLong(it) }
        }.getOrDefault(emptyList())
        if (ids.isEmpty()) return@coroutineScope emptyList()

        val sem = Semaphore(5)
        ids.map { id ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    val itemText = httpGetString("https://hacker-news.firebaseio.com/v0/item/$id.json")
                        ?: return@withPermit null
                    runCatching {
                        val obj = JSONObject(itemText)
                        val title = obj.optString("title", "").trim()
                        if (title.isBlank()) return@withPermit null
                        val score = obj.optLong("score", 0L)
                        val comments = obj.optInt("descendants", 0)
                        val link = obj.optString("url", "https://news.ycombinator.com/item?id=$id")
                        TrendingTopicItem(
                            title = title,
                            source = "Tech / HN",
                            trafficLabel = "$score pts • $comments comments",
                            trafficNumeric = score * 100L,
                            newsHeadline = "Rising developer & tech discussion",
                            newsUrl = link,
                        )
                    }.getOrNull()
                }
            }
        }.awaitAll().filterNotNull()
    }

    suspend fun researchKeywords(
        seed: String,
        region: SeoRegion,
        deepExpand: Boolean,
        liveTrendTitles: List<String> = emptyList(),
    ): KeywordResearchReport = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val cleanSeed = seed.trim().replace(Regex("\\s+"), " ")
        require(cleanSeed.isNotBlank()) { "Enter a seed keyword or topic to analyze." }

        val sourceHits = LinkedHashMap<String, MutableList<Pair<String, Int>>>()
        val sourcesQueried = mutableSetOf<String>()

        fun recordSuggestions(sourceName: String, suggestions: List<String>) {
            if (suggestions.isNotEmpty()) {
                synchronized(sourcesQueried) { sourcesQueried += sourceName }
            }
            suggestions.forEachIndexed { idx, raw ->
                val normalized = raw.trim().replace(Regex("\\s+"), " ")
                if (normalized.length < 2) return@forEachIndexed
                val key = normalized.lowercase(Locale.US)
                synchronized(sourceHits) {
                    sourceHits.getOrPut(key) { mutableListOf() }.add(sourceName to idx)
                }
            }
        }

        coroutineScope {
            val baseJobs = listOf(
                async { recordSuggestions("Google", fetchGoogleSuggest(cleanSeed, region.langCode, youtube = false)) },
                async { recordSuggestions("YouTube", fetchGoogleSuggest(cleanSeed, region.langCode, youtube = true)) },
                async { recordSuggestions("DuckDuckGo", fetchDuckDuckGoSuggest(cleanSeed)) },
                async { recordSuggestions("Wikipedia", fetchWikipediaSuggest(cleanSeed, region.langCode)) },
            )
            baseJobs.awaitAll()

            if (deepExpand) {
                val modifiers = listOf(
                    "how to $cleanSeed",
                    "what is $cleanSeed",
                    "best $cleanSeed",
                    "$cleanSeed vs",
                    "$cleanSeed for",
                    "$cleanSeed free",
                    "$cleanSeed guide",
                    "$cleanSeed tutorial",
                    "$cleanSeed review",
                    "$cleanSeed 2026",
                    "$cleanSeed a",
                    "$cleanSeed b",
                    "$cleanSeed c",
                    "$cleanSeed m",
                    "$cleanSeed p",
                    "$cleanSeed s",
                    "$cleanSeed t",
                    "$cleanSeed w",
                )
                val sem = Semaphore(6)
                modifiers.map { query ->
                    async {
                        sem.withPermit {
                            val gList = fetchGoogleSuggest(query, region.langCode, youtube = false)
                            recordSuggestions("Google", gList)
                            if (query.startsWith("how to") || query.startsWith("best") || query.endsWith("tutorial")) {
                                val ytList = fetchGoogleSuggest(query, region.langCode, youtube = true)
                                recordSuggestions("YouTube", ytList)
                            }
                        }
                    }
                }.awaitAll()
            }
        }

        // Always include the seed itself so user sees its baseline score too
        val seedKey = cleanSeed.lowercase(Locale.US)
        if (!sourceHits.containsKey(seedKey)) {
            sourceHits[seedKey] = mutableListOf("Seed" to 0)
        }

        val normalizedTrends = liveTrendTitles.map { it.lowercase(Locale.US) }
        val metrics = computeKeywordMetrics(sourceHits, normalizedTrends)
        val clusters = buildKeywordClusters(cleanSeed, metrics)
        val questions = metrics.filter { kw ->
            val low = kw.keyword.lowercase(Locale.US)
            questionPrefixes.any { low.startsWith(it) } || low.contains("?")
        }
        val seoPack = generateSeoPack(cleanSeed, metrics, clusters)

        KeywordResearchReport(
            seed = cleanSeed,
            region = region,
            deepExpanded = deepExpand,
            keywords = metrics,
            clusters = clusters,
            questionKeywords = questions,
            seoPack = seoPack,
            sourcesQueried = sourcesQueried.sorted(),
            elapsedMs = System.currentTimeMillis() - startMs,
        )
    }

    /**
     * Pure deterministic mathematical scoring for SEO keywords (unit-tested):
     * - Demand Score (0..100): Cross-engine presence + exponential rank decay `sum(weight * exp(-0.14 * rank))`
     *   + trending topic overlap boost.
     * - Difficulty Score (0..100): Inverse long-tail specificity (short 1-2 word head terms = harder,
     *   4-6+ word long-tails = easier) + commercial/transactional competition pressure + head saturation.
     * - Opportunity Score (0..100): `demand * (1 - 0.52 * difficulty / 100)` normalized cleanly.
     */
    fun computeKeywordMetrics(
        sourceHits: Map<String, List<Pair<String, Int>>>,
        liveTrendTitlesLower: List<String> = emptyList(),
    ): List<SeoKeywordMetric> {
        val metrics = sourceHits.map { (keyword, hits) ->
            val words = keyword.split(Regex("\\s+")).filter { it.isNotBlank() }
            val wordCount = words.size
            val distinctSources = hits.map { it.first }.toSet()
            val intent = classifyIntent(keyword)

            val isTrendMatch = liveTrendTitlesLower.any { trend ->
                trend.length >= 3 && (keyword.contains(trend) || trend.contains(keyword))
            }

            // Rank-weighted multi-source signal
            var rawDemand = 0.0
            val bestRankPerSource = hits.groupBy { it.first }.mapValues { (_, list) ->
                list.minOf { it.second }
            }
            bestRankPerSource.forEach { (src, bestRank) ->
                val engineWeight = when (src) {
                    "Google" -> 34.0
                    "YouTube" -> 28.0
                    "DuckDuckGo" -> 18.0
                    "Wikipedia" -> 16.0
                    else -> 12.0
                }
                val rankDecay = kotlin.math.exp(-0.12 * bestRank.coerceAtLeast(0))
                rawDemand += engineWeight * rankDecay
            }
            // Extra frequency boost when a keyword appears across multiple expansion queries
            val repeatBoost = min(14.0, ln(hits.size.toDouble() + 1.0) * 6.5)
            val trendBoost = if (isTrendMatch) 16.0 else 0.0
            val demandScore = (rawDemand + repeatBoost + trendBoost).roundToInt().coerceIn(12, 99)

            // Competition / Difficulty Index
            val lengthDifficulty = when {
                wordCount <= 1 -> 78.0
                wordCount == 2 -> 64.0
                wordCount == 3 -> 48.0
                wordCount == 4 -> 35.0
                wordCount == 5 -> 26.0
                else -> 19.0
            }
            val intentModifier = when (intent) {
                SearchIntent.COMMERCIAL -> 12.0
                SearchIntent.TRANSACTIONAL -> 15.0
                SearchIntent.NAVIGATIONAL -> 10.0
                SearchIntent.INFORMATIONAL -> -6.0
            }
            val entityBoost = if ("Wikipedia" in distinctSources) 7.0 else 0.0
            val multiEngineCompetition = (distinctSources.size - 1) * 4.5
            val difficultyScore = (lengthDifficulty + intentModifier + entityBoost + multiEngineCompetition)
                .roundToInt()
                .coerceIn(8, 96)

            // Opportunity: high demand + manageable difficulty
            val opportunityRaw = demandScore * (1.0 - 0.52 * (difficultyScore / 100.0)) +
                if (wordCount in 3..6) 8.0 else 0.0
            val opportunityScore = opportunityRaw.roundToInt().coerceIn(10, 99)

            SeoKeywordMetric(
                keyword = keyword,
                demandScore = demandScore,
                difficultyScore = difficultyScore,
                opportunityScore = opportunityScore,
                intent = intent,
                sources = distinctSources,
                wordCount = wordCount,
                isTrendingBoost = isTrendMatch,
            )
        }

        return metrics.sortedWith(
            compareByDescending<SeoKeywordMetric> { it.opportunityScore }
                .thenByDescending { it.demandScore }
                .thenBy { it.difficultyScore }
        )
    }

    fun classifyIntent(keyword: String): SearchIntent {
        val tokens = keyword.lowercase(Locale.US).split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        if (tokens.any { it in transactionalTokens }) return SearchIntent.TRANSACTIONAL
        if (tokens.any { it in commercialTokens }) return SearchIntent.COMMERCIAL
        if (tokens.any { it in navigationalTokens }) return SearchIntent.NAVIGATIONAL
        if (tokens.any { it in informationalTokens }) return SearchIntent.INFORMATIONAL
        return SearchIntent.INFORMATIONAL
    }

    fun buildKeywordClusters(seed: String, keywords: List<SeoKeywordMetric>): List<KeywordCluster> {
        val seedTokens = seed.lowercase(Locale.US).split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }.toSet()
        val bucket = LinkedHashMap<String, MutableList<SeoKeywordMetric>>()
        for (metric in keywords) {
            val tokens = metric.keyword.lowercase(Locale.US)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 3 && it !in stopWords && it !in seedTokens }
            val clusterTerm = tokens.firstOrNull() ?: continue
            bucket.getOrPut(clusterTerm) { mutableListOf() }.add(metric)
        }
        return bucket.entries
            .filter { it.value.size >= 2 }
            .map { (term, items) ->
                KeywordCluster(
                    rootTerm = term,
                    keywordCount = items.size,
                    avgOpportunity = items.map { it.opportunityScore }.average().roundToInt(),
                    topKeywords = items.take(4).map { it.keyword },
                )
            }
            .sortedWith(compareByDescending<KeywordCluster> { it.keywordCount }.thenByDescending { it.avgOpportunity })
            .take(10)
    }

    fun generateSeoPack(
        seed: String,
        keywords: List<SeoKeywordMetric>,
        clusters: List<KeywordCluster>,
    ): GeneratedSeoPack {
        val titleSeed = seed.split(" ").joinToString(" ") { w ->
            w.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        }
        val topHook = clusters.firstOrNull()?.rootTerm?.replaceFirstChar { it.titlecase(Locale.US) } ?: "Guide"
        val metaTitle = "$titleSeed: Complete $topHook & Top Tips (2026)".take(60)

        val secondaryTerms = keywords
            .filterNot { it.keyword.equals(seed, ignoreCase = true) }
            .take(4)
            .joinToString(", ") { it.keyword }
        val metaDesc = ("Discover $seed including $secondaryTerms. Actionable strategies, comparisons, and step-by-step insights.")
            .take(158)

        // YouTube tags strictly <= 500 characters
        val tagBuilder = StringBuilder()
        for (kw in keywords) {
            val candidate = if (tagBuilder.isEmpty()) kw.keyword else ", ${kw.keyword}"
            if (tagBuilder.length + candidate.length > 495) break
            tagBuilder.append(candidate)
        }

        val hashtags = keywords
            .take(12)
            .map { kw ->
                "#" + kw.keyword.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")
            }
            .filter { it.length in 3..28 }
            .distinct()
            .take(10)

        return GeneratedSeoPack(
            metaTitle = metaTitle,
            metaDescription = metaDesc,
            youtubeTags = tagBuilder.toString(),
            hashtags = hashtags,
        )
    }

    suspend fun auditWebpageSeo(rawUrl: String): UrlSeoAuditReport = withContext(Dispatchers.IO) {
        val normalized = normalizeUrl(rawUrl)
        val req = Request.Builder()
            .url(normalized)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        client.newCall(req).execute().use { resp ->
            val html = resp.body?.string().orEmpty()
            val finalUrl = resp.request.url.toString()
            analyzeHtmlSeo(
                originalUrl = normalized,
                finalUrl = finalUrl,
                httpStatus = resp.code,
                html = html,
            )
        }
    }

    /**
     * Pure deterministic HTML5 On-Page SEO Auditor (unit-tested).
     */
    fun analyzeHtmlSeo(
        originalUrl: String,
        finalUrl: String,
        httpStatus: Int,
        html: String,
    ): UrlSeoAuditReport {
        val doc = Jsoup.parse(html, finalUrl)
        val title = doc.title().trim()
        val metaDesc = doc.selectFirst("meta[name=description]")?.attr("content")?.trim()
            ?: doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim()
            ?: ""
        val canonical = doc.selectFirst("link[rel=canonical]")?.attr("abs:href")?.trim().orEmpty()
        val h1Tags = doc.select("h1").map { it.text().trim() }.filter { it.isNotBlank() }
        val h2Count = doc.select("h2").size
        val h3Count = doc.select("h3").size

        val images = doc.select("img")
        val imageCount = images.size
        val imagesWithAlt = images.count { it.attr("alt").trim().isNotEmpty() }

        val host = runCatching { URI(finalUrl).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        var internalLinks = 0
        var externalLinks = 0
        doc.select("a[href]").forEach { a ->
            val abs = a.attr("abs:href")
            if (abs.startsWith("http")) {
                val linkHost = runCatching { URI(abs).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
                if (linkHost == host || linkHost.endsWith(".$host")) internalLinks++ else externalLinks++
            }
        }

        val hasOg = doc.select("meta[property^=og:]").isNotEmpty()
        val hasTwitter = doc.select("meta[name^=twitter:]").isNotEmpty()
        val hasViewport = doc.selectFirst("meta[name=viewport]") != null
        val hasJsonLd = doc.select("script[type=application/ld+json]").isNotEmpty()

        val bodyCopy = doc.clone()
        bodyCopy.select("script, style, noscript, svg").remove()
        val visibleText = bodyCopy.body()?.text().orEmpty()
        val words = visibleText.lowercase(Locale.US)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }
        val wordCount = words.size

        val freq = LinkedHashMap<String, Int>()
        words.forEach { w ->
            if (w.length >= 3 && w !in stopWords && !w.all { it.isDigit() }) {
                freq[w] = (freq[w] ?: 0) + 1
            }
        }
        val denom = max(1, wordCount).toFloat()
        val topTerms = freq.entries
            .sortedByDescending { it.value }
            .take(12)
            .map { (term, count) ->
                TermFrequency(
                    term = term,
                    count = count,
                    densityPercent = (count * 100f) / denom,
                )
            }

        var score = 0
        val issues = mutableListOf<String>()
        val wins = mutableListOf<String>()

        // Title (20 pts)
        when {
            title.isEmpty() -> issues += "Missing <title> tag — critical for search rankings."
            title.length in 30..65 -> {
                score += 20
                wins += "Title length (${title.length} chars) is inside the optimal 30–65 range."
            }
            else -> {
                score += 12
                issues += "Title length is ${title.length} chars (ideal is 30–65 chars)."
            }
        }

        // Meta Description (15 pts)
        when {
            metaDesc.isEmpty() -> issues += "Missing meta description — Google will auto-snippet body copy."
            metaDesc.length in 90..165 -> {
                score += 15
                wins += "Meta description (${metaDesc.length} chars) fits search snippet limits."
            }
            else -> {
                score += 9
                issues += "Meta description is ${metaDesc.length} chars (ideal is 90–165 chars)."
            }
        }

        // H1 structure (15 pts)
        when (h1Tags.size) {
            1 -> {
                score += 15
                wins += "Single clean <h1> heading found."
            }
            0 -> issues += "No <h1> heading found on the page."
            else -> {
                score += 8
                issues += "Multiple <h1> tags (${h1Tags.size}) detected — prefer 1 primary <h1>."
            }
        }

        // Subheadings + Word count (15 pts)
        if (h2Count >= 1) {
            score += 5
            wins += "Structured with $h2Count <h2> and $h3Count <h3> subheadings."
        } else {
            issues += "No <h2> subheadings to break up topical hierarchy."
        }
        when {
            wordCount >= 300 -> {
                score += 10
                wins += "Substantial indexable content ($wordCount words)."
            }
            wordCount >= 100 -> {
                score += 6
                issues += "Thin content ($wordCount words) — consider 300+ words for stronger topical depth."
            }
            else -> issues += "Very low visible text ($wordCount words) — page may be JS-rendered or thin."
        }

        // Canonical + Mobile Viewport (15 pts)
        if (canonical.isNotEmpty()) {
            score += 8
            wins += "Canonical URL declared."
        } else {
            issues += "Missing <link rel=\"canonical\"> tag."
        }
        if (hasViewport) {
            score += 7
            wins += "Mobile viewport meta tag present."
        } else {
            issues += "Missing mobile <meta name=\"viewport\"> tag."
        }

        // Image Alt Coverage (10 pts)
        if (imageCount == 0 || imagesWithAlt == imageCount) {
            score += 10
            wins += if (imageCount == 0) "No broken/unlabeled images." else "100% image alt text coverage ($imagesWithAlt/$imageCount)."
        } else {
            val pct = (imagesWithAlt * 100) / imageCount
            score += (pct / 10).coerceIn(2, 8)
            issues += "${imageCount - imagesWithAlt} of $imageCount images are missing alt attributes."
        }

        // Social & Schema (10 pts)
        if (hasOg) {
            score += 5
            wins += "Open Graph social tags detected."
        } else {
            issues += "Missing Open Graph (og:*) tags for rich social previews."
        }
        if (hasJsonLd) {
            score += 5
            wins += "Structured Data (JSON-LD schema) detected."
        } else {
            issues += "No JSON-LD structured data found."
        }

        return UrlSeoAuditReport(
            url = originalUrl,
            finalUrl = finalUrl,
            httpStatus = httpStatus,
            title = title,
            titleLength = title.length,
            metaDescription = metaDesc,
            metaDescriptionLength = metaDesc.length,
            canonicalUrl = canonical,
            h1Tags = h1Tags,
            h2Count = h2Count,
            h3Count = h3Count,
            wordCount = wordCount,
            imageCount = imageCount,
            imagesWithAlt = imagesWithAlt,
            internalLinks = internalLinks,
            externalLinks = externalLinks,
            hasOpenGraph = hasOg,
            hasTwitterCard = hasTwitter,
            hasViewportMeta = hasViewport,
            hasStructuredDataJsonLd = hasJsonLd,
            topTerms = topTerms,
            healthScore = score.coerceIn(0, 100),
            issues = issues,
            wins = wins,
        )
    }

    fun exportKeywordsCsv(report: KeywordResearchReport): String {
        val sb = StringBuilder()
        sb.appendLine("Keyword,OpportunityScore,DemandScore,DifficultyScore,SearchIntent,WordCount,TrendingBoost,Sources")
        report.keywords.forEach { kw ->
            val safeKw = "\"" + kw.keyword.replace("\"", "\"\"") + "\""
            val srcs = "\"" + kw.sources.sorted().joinToString(" | ") + "\""
            sb.appendLine("$safeKw,${kw.opportunityScore},${kw.demandScore},${kw.difficultyScore},${kw.intent.label},${kw.wordCount},${kw.isTrendingBoost},$srcs")
        }
        return sb.toString()
    }

    private fun fetchGoogleSuggest(query: String, lang: String, youtube: Boolean): List<String> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val dsParam = if (youtube) "&ds=yt" else ""
        val url = "https://suggestqueries.google.com/complete/search?client=firefox&hl=$lang$dsParam&q=$enc"
        val body = httpGetString(url) ?: return emptyList()
        return runCatching {
            val root = JSONArray(body)
            val arr = root.optJSONArray(1) ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList())
    }

    private fun fetchDuckDuckGoSuggest(query: String): List<String> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://duckduckgo.com/ac/?q=$enc&type=list"
        val body = httpGetString(url) ?: return emptyList()
        return runCatching {
            val root = JSONArray(body)
            val arr = root.optJSONArray(1) ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList())
    }

    private fun fetchWikipediaSuggest(query: String, lang: String): List<String> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://$lang.wikipedia.org/w/api.php?action=opensearch&search=$enc&limit=10&namespace=0&format=json"
        val body = httpGetString(url) ?: return emptyList()
        return runCatching {
            val root = JSONArray(body)
            val arr = root.optJSONArray(1) ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList())
    }

    private fun httpGetString(url: String, extraHeaders: Map<String, String> = emptyMap()): String? {
        return runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
            extraHeaders.forEach { (k, v) -> builder.header(k, v) }
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        }.getOrNull()
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotBlank()) { "Please enter a valid URL." }
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun formatCompactCount(n: Long): String = when {
        n >= 1_000_000L -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
        n >= 1_000L -> String.format(Locale.US, "%.1fK", n / 1_000.0)
        else -> n.toString()
    }
}
