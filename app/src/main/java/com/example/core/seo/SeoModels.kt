package com.example.core.seo

enum class SeoRegion(
    val code: String,
    val label: String,
    val wikiProject: String,
    val langCode: String,
) {
    US("US", "United States", "en.wikipedia", "en"),
    GB("GB", "United Kingdom", "en.wikipedia", "en"),
    IN("IN", "India", "en.wikipedia", "en"),
    CA("CA", "Canada", "en.wikipedia", "en"),
    AU("AU", "Australia", "en.wikipedia", "en"),
    JP("JP", "Japan", "ja.wikipedia", "ja"),
    KR("KR", "South Korea", "ko.wikipedia", "ko"),
    DE("DE", "Germany", "de.wikipedia", "de"),
    BR("BR", "Brazil", "pt.wikipedia", "pt"),
    FR("FR", "France", "fr.wikipedia", "fr"),
}

enum class SearchIntent(val label: String) {
    INFORMATIONAL("Informational"),
    COMMERCIAL("Commercial"),
    TRANSACTIONAL("Transactional"),
    NAVIGATIONAL("Navigational"),
}

enum class KeywordSortMode(val label: String) {
    OPPORTUNITY("Best Opportunity"),
    DEMAND("Highest Demand"),
    LOW_DIFFICULTY("Easiest Rank"),
    LONG_TAIL("Longest Tail"),
}

data class TrendingTopicItem(
    val title: String,
    val source: String,
    val trafficLabel: String,
    val trafficNumeric: Long,
    val newsHeadline: String = "",
    val newsUrl: String = "",
    val pictureUrl: String = "",
    val publishedLabel: String = "",
    val relatedQueries: List<String> = emptyList(),
)

data class SeoKeywordMetric(
    val keyword: String,
    val demandScore: Int,
    val difficultyScore: Int,
    val opportunityScore: Int,
    val intent: SearchIntent,
    val sources: Set<String>,
    val wordCount: Int,
    val isTrendingBoost: Boolean = false,
)

data class KeywordCluster(
    val rootTerm: String,
    val keywordCount: Int,
    val avgOpportunity: Int,
    val topKeywords: List<String>,
)

data class GeneratedSeoPack(
    val metaTitle: String,
    val metaDescription: String,
    val youtubeTags: String,
    val hashtags: List<String>,
)

data class KeywordResearchReport(
    val seed: String,
    val region: SeoRegion,
    val deepExpanded: Boolean,
    val keywords: List<SeoKeywordMetric>,
    val clusters: List<KeywordCluster>,
    val questionKeywords: List<SeoKeywordMetric>,
    val seoPack: GeneratedSeoPack,
    val sourcesQueried: List<String>,
    val elapsedMs: Long,
)

data class TermFrequency(
    val term: String,
    val count: Int,
    val densityPercent: Float,
)

data class UrlSeoAuditReport(
    val url: String,
    val finalUrl: String,
    val httpStatus: Int,
    val title: String,
    val titleLength: Int,
    val metaDescription: String,
    val metaDescriptionLength: Int,
    val canonicalUrl: String,
    val h1Tags: List<String>,
    val h2Count: Int,
    val h3Count: Int,
    val wordCount: Int,
    val imageCount: Int,
    val imagesWithAlt: Int,
    val internalLinks: Int,
    val externalLinks: Int,
    val hasOpenGraph: Boolean,
    val hasTwitterCard: Boolean,
    val hasViewportMeta: Boolean,
    val hasStructuredDataJsonLd: Boolean,
    val topTerms: List<TermFrequency>,
    val healthScore: Int,
    val issues: List<String>,
    val wins: List<String>,
)
