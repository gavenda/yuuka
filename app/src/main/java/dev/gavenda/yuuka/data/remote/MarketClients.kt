package dev.gavenda.yuuka.data.remote

import dev.gavenda.yuuka.data.model.EtfMatch
import dev.gavenda.yuuka.domain.ETF_PREFIX
import dev.gavenda.yuuka.domain.EtfExchanges
import dev.gavenda.yuuka.domain.FUND_PREFIX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow
import kotlin.math.roundToLong

private const val USER_AGENT = "Mozilla/5.0 (compatible; Yuuka)"

/** One unit of the source currency in the destination's, and the day it was published for. */
data class ExchangeRate(val rate: Double, val date: String, val source: String)

/**
 * Direct on-device FX client:
 * Frankfurter (ECB historical & latest rates) with fallback to open.er-api.com for today.
 */
class FxClient(
    private val http: OkHttpClient,
    private val json: Json,
) {
    private data class CachedRate(val rate: ExchangeRate, val expiresAtMs: Long)
    private val cache = ConcurrentHashMap<String, CachedRate>()

    suspend fun exchangeRate(from: String, to: String, date: String): ExchangeRate? = withContext(Dispatchers.IO) {
        if (from == to) return@withContext ExchangeRate(1.0, date, "identity")
        val today = Instant.now().atZone(ZoneOffset.UTC).toLocalDate().toString()
        val day = if (date < today) date else today
        val key = "$from:$to:$day"
        val nowMs = System.currentTimeMillis()
        cache[key]?.takeIf { it.expiresAtMs > nowMs }?.let { return@withContext it.rate }

        val found = runCatching {
            fromFrankfurter(from, to, if (day < today) day else null)
                ?: if (day == today) fromOpenErApi(from, to, today) else null
        }.getOrNull() ?: return@withContext null

        val ttlMs = if (day < today) 30L * 24 * 3600_000 else 3600_000L
        cache[key] = CachedRate(found, nowMs + ttlMs)
        found
    }

    private fun fromFrankfurter(from: String, to: String, date: String?): ExchangeRate? {
        val url = "https://api.frankfurter.dev/v1/${date ?: "latest"}?base=$from&symbols=$to"
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = json.parseToJsonElement(resp.body.string()).jsonObject
            val publishedDate = body["date"]?.jsonPrimitive?.contentOrNull ?: return null
            val rate = body["rates"]?.jsonObject?.get(to)?.jsonPrimitive?.doubleOrNull ?: return null
            return if (rate > 0) ExchangeRate(rate, publishedDate, "ecb") else null
        }
    }

    private fun fromOpenErApi(from: String, to: String, today: String): ExchangeRate? {
        val url = "https://open.er-api.com/v6/latest/$from"
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = json.parseToJsonElement(resp.body.string()).jsonObject
            if (body["result"]?.jsonPrimitive?.contentOrNull != "success") return null
            val rate = body["rates"]?.jsonObject?.get(to)?.jsonPrimitive?.doubleOrNull ?: return null
            return if (rate > 0) ExchangeRate(rate, today, "open-er-api") else null
        }
    }
}

data class PhisixStockQuote(
    val symbol: String,
    val name: String,
    val priceE4: Long,
    val changeBp: Long?,
)

/**
 * Direct on-device PSE stock price & logo client mirroring `server/investments.ts`:
 * PHISIX (`stocks.json` + historical closes) and PSE Edge company logo lookup.
 */
class PhisixClient(
    private val http: OkHttpClient,
    private val json: Json,
) {
    companion object {
        private const val PHISIX = "https://phisix-api3.appspot.com"
        private const val PSE_EDGE = "https://edge.pse.com.ph"

        /** Manila (UTC+8) latest trading close day (after 15:30 Manila, rolling weekends to Friday). */
        fun latestCloseDay(now: Instant = Instant.now()): String {
            val manila = now.atOffset(ZoneOffset.ofHours(8))
            var day = manila.toLocalDate()
            val minutes = manila.hour * 60 + manila.minute
            if (minutes < 15 * 60 + 30) day = day.minusDays(1)
            while (day.dayOfWeek.value >= 6) day = day.minusDays(1)
            return day.toString()
        }

        fun companyIdOf(html: String, symbol: String): String? {
            val escaped = Regex.escape(symbol)
            val match = Regex("""cmDetail\('(\d+)','\d+'\);return false;">$escaped</a>""").find(html)
            return match?.groupValues?.getOrNull(1)
        }

        fun logoUrlOf(html: String): String? {
            val match = Regex("""<img src="(/clogo/[^"]+)"""").find(html) ?: return null
            return "$PSE_EDGE${match.groupValues[1]}"
        }
    }

    suspend fun fetchAllStocks(): List<PhisixStockQuote>? = withContext(Dispatchers.IO) {
        fetchStockList("$PHISIX/stocks.json")
    }

    suspend fun fetchHistoricalClose(symbol: String, day: String): Long? = withContext(Dispatchers.IO) {
        val enc = URLEncoder.encode(symbol, "UTF-8")
        val list = fetchStockList("$PHISIX/stocks/$enc.$day.json") ?: return@withContext null
        list.firstOrNull { it.symbol == symbol }?.priceE4
    }

    private fun fetchStockList(url: String): List<PhisixStockQuote>? {
        val req = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = json.parseToJsonElement(resp.body.string()).jsonObject
            val stocks = root["stocks"]?.jsonArray ?: return null
            return stocks.mapNotNull { elem ->
                val obj = elem.jsonObject
                val sym = obj["symbol"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: sym
                val priceObj = obj["price"]?.jsonObject ?: return@mapNotNull null
                if (priceObj["currency"]?.jsonPrimitive?.contentOrNull != "PHP") return@mapNotNull null
                val amount = priceObj["amount"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val pct = obj["percentChange"]?.jsonPrimitive?.doubleOrNull
                PhisixStockQuote(
                    symbol = sym,
                    name = name,
                    priceE4 = (amount * 10_000.0).roundToLong(),
                    changeBp = pct?.let { (it * 100.0).roundToLong() },
                )
            }
        }
    }

    suspend fun fetchLogo(symbol: String): String? = withContext(Dispatchers.IO) {
        val formBody = FormBody.Builder()
            .add("keyword", symbol)
            .add("pageNo", "1")
            .build()
        val searchReq = Request.Builder()
            .url("$PSE_EDGE/companyDirectory/search.ax")
            .post(formBody)
            .build()
        val companyId = http.newCall(searchReq).execute().use { resp ->
            if (!resp.isSuccessful) error("PSE Edge search answered ${resp.code}.")
            companyIdOf(resp.body.string(), symbol)
        } ?: return@withContext null

        val pageReq = Request.Builder().url("$PSE_EDGE/companyInformation/form.do?cmpy_id=$companyId").build()
        http.newCall(pageReq).execute().use { resp ->
            if (!resp.isSuccessful) error("PSE Edge company page answered ${resp.code}.")
            logoUrlOf(resp.body.string())
        }
    }
}

data class UitfProvider(val id: Int, val name: String)
data class UitfNavpu(val fundId: String, val name: String, val classification: String, val navE4: Long)
data class UitfPageResult(val asOf: String, val providers: List<UitfProvider>, val funds: List<UitfNavpu>)

/** Direct on-device UITF scraper mirroring `server/funds.ts`. */
class UitfClient(private val http: OkHttpClient) {
    companion object {
        private const val UITF = "https://www.uitf.com.ph"
        private const val PESO_ICON = "philippine-peso"
        private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

        fun fundSymbol(fundId: String): String = "$FUND_PREFIX$fundId"

        fun plainText(html: String): String = html
            .replace(Regex("<[^>]*>"), "")
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace(Regex("&#0?39;|&apos;"), "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        fun parseNavE4(text: String): Long? {
            val match = Regex("""^(\d{1,3}(?:,\d{3})*|\d+)(?:\.(\d{1,8}))?$""").matchEntire(text.trim()) ?: return null
            val whole = match.groupValues[1].replace(",", "").toLongOrNull() ?: return null
            val fraction = match.groupValues[2].padEnd(5, '0')
            val value = whole * 10_000L + fraction.take(4).toLong() + if (fraction[4] >= '5') 1L else 0L
            return value.takeIf { it > 0 }
        }

        fun parseProviders(html: String): List<UitfProvider> =
            Regex("""<option value='(\d+)'>([^<]*)""").findAll(html).mapNotNull { m ->
                val name = plainText(m.groupValues[2])
                if (name.isEmpty()) null else UitfProvider(m.groupValues[1].toInt(), name)
            }.toList()

        fun parseAsOf(html: String): String? {
            val match = Regex("""as of\s+([A-Z][a-z]{2})\s+(\d{1,2}),\s+(\d{4})""").find(html) ?: return null
            val monthIdx = MONTHS.indexOf(match.groupValues[1])
            if (monthIdx < 0) return null
            return "%s-%02d-%02d".format(match.groupValues[3], monthIdx + 1, match.groupValues[2].toInt())
        }

        fun parseNavpus(html: String): List<UitfNavpu> {
            val page = html.replace(Regex("<!--[\\s\\S]*?-->"), "")
            val funds = mutableListOf<UitfNavpu>()
            var classification = ""
            var peso = false
            val blockRe = Regex("""<div class="table-title[^"]*">([\s\S]*?)</div>|<tr>([\s\S]*?)</tr>""")
            for (match in blockRe.findAll(page)) {
                val titleBlock = match.groups[1]?.value
                if (titleBlock != null) {
                    val icon = Regex("""images/icons/([a-z-]+)\.png""").find(titleBlock)?.groupValues?.getOrNull(1)
                    peso = icon == PESO_ICON
                    classification = plainText(Regex("""<h3[^>]*>([\s\S]*?)</h3>""").find(titleBlock)?.groupValues?.getOrNull(1) ?: "")
                    continue
                }
                val rowHtml = match.groups[2]?.value ?: continue
                val link = Regex("""fund_id=(\d+)[^"]*">([\s\S]*?)</a>""").find(rowHtml)
                if (link == null || !peso) continue
                val cells = Regex("""<td[^>]*>([\s\S]*?)</td>""").findAll(rowHtml).map { plainText(it.groupValues[1]) }.toList()
                val navE4 = parseNavE4(cells.getOrNull(1) ?: "") ?: continue
                val name = plainText(link.groupValues[2])
                if (name.isEmpty()) continue
                funds += UitfNavpu(link.groupValues[1], name.take(200), classification, navE4)
            }
            return funds
        }
    }

    suspend fun fetchProviders(): List<UitfProvider> = withContext(Dispatchers.IO) {
        parseProviders(fetchPage("daily_navpu.php"))
    }

    suspend fun fetchProviderPage(bankId: Int): UitfPageResult? = withContext(Dispatchers.IO) {
        val html = fetchPage("daily_navpu.php?bank_id=$bankId")
        val asOf = parseAsOf(html) ?: return@withContext null
        UitfPageResult(
            asOf = asOf,
            providers = parseProviders(html),
            funds = parseNavpus(html),
        )
    }

    private fun fetchPage(path: String): String {
        val req = Request.Builder()
            .url("$UITF/$path")
            .header("Accept", "text/html")
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("uitf.com.ph answered ${resp.code} for $path.")
            return resp.body.string()
        }
    }
}

data class EtfChartData(
    val symbol: String,
    val name: String,
    val currency: String,
    val exchange: String,
    val priceE4: Long,
    val changeBp: Long?,
    val asOf: String,
    val closes: List<Pair<String, Long>>,
)

/** Direct on-device Yahoo Finance ETF client mirroring `server/etfs.ts`. */
class YahooEtfClient(
    private val http: OkHttpClient,
    private val json: Json,
) {
    companion object {
        private const val YAHOO = "https://query1.finance.yahoo.com"
        private val YAHOO_SYMBOL = Regex("""^[A-Z0-9]{1,6}(?:\.L)?$""")
        private val US_EXCHANGES = setOf("NYQ", "NMS", "NGM", "NCM", "NAS", "PCX", "ASE", "BTS", "NYSEArca")
        private val CUR_RE = Regex("^[A-Z]{3}$")

        fun etfSymbol(yahooSymbol: String): String = "$ETF_PREFIX$yahooSymbol"
        fun exchangeOf(yahooSymbol: String): String = if (yahooSymbol.endsWith(".L")) EtfExchanges.LSE else EtfExchanges.US
    }

    suspend fun search(query: String): List<EtfMatch> = withContext(Dispatchers.IO) {
        val enc = URLEncoder.encode(query, "UTF-8")
        val root = fetchJson("/v1/finance/search?q=$enc&quotesCount=20&newsCount=0&listsCount=0") ?: return@withContext emptyList()
        val quotes = root["quotes"]?.jsonArray ?: return@withContext emptyList()
        val matches = mutableListOf<EtfMatch>()
        for (elem in quotes) {
            val q = elem.jsonObject
            if (q["quoteType"]?.jsonPrimitive?.contentOrNull != "ETF") continue
            val sym = q["symbol"]?.jsonPrimitive?.contentOrNull ?: continue
            if (!YAHOO_SYMBOL.matches(sym)) continue
            val exchange = exchangeOf(sym)
            val rawEx = q["exchange"]?.jsonPrimitive?.contentOrNull ?: ""
            if (if (exchange == EtfExchanges.LSE) rawEx != "LSE" else rawEx !in US_EXCHANGES) continue
            val name = (q["longname"]?.jsonPrimitive?.contentOrNull
                ?: q["shortname"]?.jsonPrimitive?.contentOrNull
                ?: sym).trim().take(200)
            matches += EtfMatch(etfSymbol(sym), name, exchange)
            if (matches.size >= 8) break
        }
        matches
    }

    suspend fun fetchChart(symbol: String, range: String = "1y"): EtfChartData? = withContext(Dispatchers.IO) {
        if (!symbol.startsWith(ETF_PREFIX)) return@withContext null
        val yahoo = symbol.removePrefix(ETF_PREFIX)
        if (!YAHOO_SYMBOL.matches(yahoo)) return@withContext null
        val enc = URLEncoder.encode(yahoo, "UTF-8")
        val root = fetchJson("/v8/finance/chart/$enc?range=$range&interval=1d") ?: return@withContext null
        val result = root["chart"]?.jsonObject?.get("result")?.jsonArray?.firstOrNull()?.jsonObject ?: return@withContext null
        val meta = result["meta"]?.jsonObject ?: return@withContext null
        if (meta["instrumentType"]?.jsonPrimitive?.contentOrNull != "ETF") return@withContext null
        val rawCurrency = meta["currency"]?.jsonPrimitive?.contentOrNull ?: return@withContext null
        val pence = rawCurrency == "GBp"
        val currency = if (pence) "GBP" else rawCurrency.uppercase()
        if (!CUR_RE.matches(currency)) return@withContext null

        val hint = (meta["priceHint"]?.jsonPrimitive?.intOrNull ?: 2).coerceIn(0, 4)
        val scale = 10.0.pow(hint)
        fun toE4(close: Double): Long {
            val quoted = (close * scale).roundToLong()
            return if (pence) ((quoted * 100.0) / scale).roundToLong() else ((quoted * 10_000.0) / scale).roundToLong()
        }

        val gmtOffset = meta["gmtoffset"]?.jsonPrimitive?.longOrNull ?: 0L
        val stamps = result["timestamp"]?.jsonArray.orEmpty()
        val closesArr = result["indicators"]?.jsonObject?.get("quote")?.jsonArray
            ?.firstOrNull()?.jsonObject?.get("close")?.jsonArray.orEmpty()

        val byDay = sortedMapOf<String, Long>()
        stamps.forEachIndexed { idx, stampElem ->
            val stamp = stampElem.jsonPrimitive.longOrNull ?: return@forEachIndexed
            val close = closesArr.getOrNull(idx)?.jsonPrimitive?.doubleOrNull ?: return@forEachIndexed
            if (close <= 0.0) return@forEachIndexed
            val day = Instant.ofEpochSecond(stamp + gmtOffset).atZone(ZoneOffset.UTC).toLocalDate().toString()
            byDay[day] = toE4(close)
        }
        val closes = byDay.entries.map { it.key to it.value }
        val last = closes.lastOrNull() ?: return@withContext null
        val before = closes.dropLast(1).lastOrNull()
        val changeBp = before?.let { (((last.second - it.second) * 10_000.0) / it.second).roundToLong() }
        val name = (meta["longName"]?.jsonPrimitive?.contentOrNull
            ?: meta["shortName"]?.jsonPrimitive?.contentOrNull
            ?: yahoo).trim().take(200)

        EtfChartData(
            symbol = symbol,
            name = name.ifEmpty { yahoo },
            currency = currency,
            exchange = exchangeOf(yahoo),
            priceE4 = last.second,
            changeBp = changeBp,
            asOf = last.first,
            closes = closes,
        )
    }

    private fun fetchJson(path: String): JsonObject? {
        val req = Request.Builder()
            .url("$YAHOO$path")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) error("Yahoo Finance answered ${resp.code} for $path.")
            return json.parseToJsonElement(resp.body.string()).jsonObject
        }
    }
}
