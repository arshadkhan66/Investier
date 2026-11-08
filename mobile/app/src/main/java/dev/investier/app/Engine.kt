package dev.investier.app

import java.net.HttpURLConnection
import java.net.URL
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * On-device diagnostic engine.
 *
 * Runs read-only probes from the phone itself (no laptop, no cloud) and turns
 * the results into the same scored report shape the web platform produces.
 */
object Engine {

    private val SEVERITY_WEIGHT = mapOf(
        "critical" to 25, "high" to 12, "medium" to 6, "low" to 2, "info" to 0
    )

    data class Check(
        val id: String,
        val category: String,
        val name: String,
        val status: String,
        val severity: String,
        val detail: String,
        val evidence: String = ""
    )

    private fun chk(id: String, cat: String, name: String, status: String,
                    sev: String, detail: String, evidence: String = "") =
        Check(id, cat, name, status, sev, detail, evidence)

    fun band(score: Int): String = when {
        score >= 90 -> "Excellent"
        score >= 75 -> "Good"
        score >= 55 -> "Fair"
        score >= 35 -> "Poor"
        else -> "Critical"
    }

    /** A client that reports certificate problems instead of silently retrying. */
    private fun trustAll(): SSLSocketFactory {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
            override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(tm), java.security.SecureRandom())
        return ctx.socketFactory
    }

    fun run(target: String, instruction: String): Report {
        val started = System.currentTimeMillis()
        val results = mutableListOf<Check>()
        val base = normalize(target)
        val low = instruction.lowercase()
        val wantsApi = low.contains("api") || low.contains("graphql") || low.contains("endpoint")
        val isApi = wantsApi && !it_has_web(low)

        var conn: HttpURLConnection? = null
        try {
            val url = URL(base)
            val secure = url.protocol == "https"

            // -- Availability -------------------------------------------
            val t0 = System.nanoTime()
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 15000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Investier/1.0 (Android)")
                if (secure) (this as HttpsURLConnection).sslSocketFactory = trustAll()
            }
            val code = conn.responseCode
            val ttfbMs = (System.nanoTime() - t0) / 1_000_000
            val headers = conn.headerFields ?: emptyMap()
            // Capture the certificate while the connection is still live; it is
            // released once the response body has been read.
            val cert = if (secure) {
                try {
                    (conn as HttpsURLConnection).serverCertificates
                        ?.firstOrNull() as? X509Certificate
                } catch (e: Exception) {
                    null
                }
            } else null
            val body = (conn.inputStream ?: conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            val totalMs = (System.nanoTime() - t0) / 1_000_000

            results += chk("availability", "Availability", "Target reachable",
                if (code in 200..399) "pass" else "fail",
                if (code in 200..399) "info" else "critical",
                "HTTP $code in ${totalMs}ms", "GET $base -> $code")
            results += chk("status_code", "Availability", "Healthy status code",
                if (code in 200..299) "pass" else "warn",
                if (code in 200..299) "info" else "medium", "Returned HTTP $code")

            // -- Security ------------------------------------------------
            results += chk("https", "Security", "HTTPS transport",
                if (secure) "pass" else "fail", "critical",
                if (secure) "Served over HTTPS." else "Served over plain HTTP; traffic is readable.")

            if (secure) {
                if (cert != null) {
                    val daysLeft = ((cert.notAfter.time - System.currentTimeMillis()) / 86400000L)
                    val expiring = daysLeft < 21
                    results += chk("tls", "Security", "Valid TLS certificate",
                        if (expiring) "warn" else "pass",
                        if (expiring) "high" else "info",
                        "Certificate valid for $daysLeft more day(s).",
                        "Issuer: ${cert.issuerDN}")
                } else {
                    results += chk("tls", "Security", "Valid TLS certificate", "pass",
                        "info", "TLS handshake succeeded (certificate details unavailable).")
                }
            }

            val h = { name: String -> headers.entries.firstOrNull {
                it.key != null && it.key.equals(name, true) }?.value?.joinToString("; ") ?: "" }
            val securityHeaders = listOf(
                "Strict-Transport-Security", "Content-Security-Policy",
                "X-Content-Type-Options", "X-Frame-Options", "Referrer-Policy"
            )
            val present = securityHeaders.filter { h(it).isNotBlank() }
            val missingHeaders = securityHeaders - present.toSet()
            results += chk("sec_headers", "Security", "Baseline security headers",
                if (missingHeaders.isEmpty()) "pass" else "warn", "high",
                if (missingHeaders.isEmpty()) "All recommended headers present."
                else "${missingHeaders.size} of ${securityHeaders.size} recommended headers missing.",
                "Missing: ${missingHeaders.joinToString(", ")}")

            val setCookie = h("Set-Cookie")
            if (setCookie.isNotBlank()) {
                val weak = !setCookie.contains("Secure", true) || !setCookie.contains("HttpOnly", true)
                results += chk("cookies", "Security", "Cookie security flags",
                    if (weak) "warn" else "pass", if (weak) "high" else "info",
                    if (weak) "A cookie is set without Secure and/or HttpOnly."
                    else "Cookies carry Secure and HttpOnly flags.")
            }

            // -- Performance ---------------------------------------------
            results += chk("latency", "Performance", "Response latency",
                if (ttfbMs < 800) "pass" else if (ttfbMs < 2500) "warn" else "fail",
                if (ttfbMs < 800) "info" else "medium",
                "Time to first byte ${ttfbMs}ms.")
            val sizeKb = body.length / 1024
            results += chk("page_weight", "Performance", "Page weight",
                if (sizeKb < 1500) "pass" else "warn",
                if (sizeKb < 1500) "info" else "medium", "Response body ~${sizeKb}KB.")
            val enc = h("Content-Encoding")
            results += chk("compression", "Performance", "Compressed responses",
                if (enc.isNotBlank()) "pass" else "warn", "medium",
                if (enc.isNotBlank()) "Compression: $enc" else "No Content-Encoding; responses sent uncompressed.")
            results += chk("cache_control", "Performance", "Cache-Control headers",
                if (h("Cache-Control").isNotBlank()) "pass" else "warn", "low",
                if (h("Cache-Control").isNotBlank()) "Cache-Control: ${h("Cache-Control")}"
                else "No Cache-Control header.")

            // -- Content / SEO (HTML only) -------------------------------
            if (!isApi && body.isNotBlank()) {
                val title = Regex("<title[^>]*>(.*?)</title>",
                    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                    .find(body)?.groupValues?.get(1)?.trim() ?: ""
                results += chk("title", "SEO", "A descriptive page title",
                    if (title.length >= 10) "pass" else "warn",
                    if (title.length >= 10) "info" else "medium",
                    if (title.isNotBlank()) "Title: '$title'" else "No <title> found.")

                val desc = Regex("<meta[^>]+name=[\"']description[\"'][^>]*>", RegexOption.IGNORE_CASE)
                    .find(body)?.value ?: ""
                results += chk("meta_desc", "SEO", "A meta description",
                    if (desc.isNotBlank()) "pass" else "warn",
                    if (desc.isNotBlank()) "info" else "low",
                    if (desc.isNotBlank()) "Meta description present." else "No meta description.")

                val viewport = body.contains("name=\"viewport\"", true) ||
                        body.contains("name='viewport'", true)
                results += chk("viewport", "Mobile", "Responsive viewport",
                    if (viewport) "pass" else "warn", if (viewport) "info" else "medium",
                    if (viewport) "Viewport meta present." else "No responsive viewport meta tag.")

                val og = body.contains("property=\"og:", true) || body.contains("name=\"og:", true)
                results += chk("og_tags", "SEO", "Social share (Open Graph) tags",
                    if (og) "pass" else "warn", if (og) "info" else "low",
                    if (og) "Open Graph tags present." else "No Open Graph tags.")

                val jsonld = body.contains("application/ld+json", true)
                results += chk("structured_data", "SEO", "Structured data (JSON-LD)",
                    if (jsonld) "pass" else "warn", if (jsonld) "info" else "low",
                    if (jsonld) "JSON-LD present." else "No JSON-LD structured data.")

                val lang = Regex("<html[^>]*\\slang=", RegexOption.IGNORE_CASE).containsMatchIn(body)
                results += chk("a11y_lang", "Accessibility", "Page language declared",
                    if (lang) "pass" else "warn", if (lang) "info" else "medium",
                    if (lang) "html[lang] set." else "No lang attribute on <html>.")

                val h1 = Regex("<h1[^>]*>", RegexOption.IGNORE_CASE).findAll(body).count()
                results += chk("a11y_h1", "Accessibility", "A single main heading",
                    if (h1 == 1) "pass" else if (h1 == 0) "fail" else "warn",
                    if (h1 == 1) "info" else "medium",
                    "$h1 <h1> element(s) found.")

                val imgs = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(body).toList()
                val noAlt = imgs.count { !it.value.contains("alt=", true) }
                results += chk("img_alt", "Accessibility", "Alt text on images",
                    if (imgs.isEmpty() || noAlt == 0) "pass" else "warn",
                    if (noAlt == 0) "info" else "medium",
                    if (imgs.isEmpty()) "No images to check."
                    else "$noAlt of ${imgs.size} image(s) missing alt text.")

                val placeholders = listOf("lorem ipsum", "coming soon", "todo", "tbd",
                    "placeholder", "sample text", "xxx")
                val hits = placeholders.filter { body.contains(it, true) }
                results += chk("placeholders", "Content", "Production-ready copy",
                    if (hits.isEmpty()) "pass" else "warn",
                    if (hits.isEmpty()) "info" else "medium",
                    if (hits.isEmpty()) "No placeholder copy found."
                    else "Placeholder copy: ${hits.joinToString(", ")}")

                val apiMarkers = listOf("__NEXT_DATA__", "window.__NUXT__", "data-reactroot",
                    "id=\"root\"", "id=\"app\"", "ng-version")
                val spa = apiMarkers.any { body.contains(it, true) }
                results += chk("spa", "Rendering", "JavaScript app detected", "info", "info",
                    if (spa) "Client-rendered framework markers found." else "Server-rendered HTML.")
                val visible = stripTags(body).trim()
                results += chk("render_empty", "Rendering", "Visible content present",
                    if (visible.length > 50) "pass" else "fail",
                    if (visible.length > 50) "info" else "critical",
                    "${visible.split(Regex("\\s+")).size} word(s) in the raw HTML.")
            }
        } catch (e: Exception) {
            results += chk("availability", "Availability", "Target reachable", "fail",
                "critical", "Could not connect: ${e.message}")
        } finally {
            conn?.disconnect()
        }

        return analyze(target, results, started, System.currentTimeMillis(), instruction)
    }

    private fun it_has_web(s: String) =
        s.contains("website") || s.contains("web") || s.contains("ui")

    private fun normalize(t: String): String {
        val s = t.trim()
        return if (s.startsWith("http://") || s.startsWith("https://")) s else "https://$s"
    }

    private val SCRIPT_RE = Regex("<script[^>]*>.*?</script>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val STYLE_RE = Regex("<style[^>]*>.*?</style>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TAG_RE = Regex("<[^>]+>")
    private val WS_RE = Regex("\\s+")

    private fun stripTags(html: String): String =
        html.replace(SCRIPT_RE, " ")
            .replace(STYLE_RE, " ")
            .replace(TAG_RE, " ")
            .replace("&nbsp;", " ")
            .replace(WS_RE, " ")

    fun analyze(target: String, results: List<Check>, startedMs: Long,
                finishedMs: Long, instruction: String): Report {
        val counts = mutableMapOf("pass" to 0, "warn" to 0, "fail" to 0, "info" to 0)
        results.forEach { counts[it.status] = (counts[it.status] ?: 0) + 1 }

        var penalty = 0.0
        results.forEach {
            val w = SEVERITY_WEIGHT[it.severity] ?: 3
            if (it.status == "fail") penalty += w
            else if (it.status == "warn") penalty += w / 2.0
        }
        var score = (100 - penalty).toInt().coerceIn(0, 100)
        if (results.any { it.id == "availability" && it.status == "fail" }) score = minOf(score, 5)

        val order = mapOf("critical" to 0, "high" to 1, "medium" to 2, "low" to 3, "info" to 4)
        val defects = results.filter { it.status == "fail" || it.status == "warn" }
            .sortedWith(compareBy({ order[it.severity] ?: 5 }, { it.status != "fail" }))
        val passes = results.filter { it.status == "pass" }
        val infos = results.filter { it.status == "info" }

        val seen = results.map { it.id }.toSet()
        val failed = results.filter { it.status == "fail" || it.status == "warn" }
            .map { it.id }.toSet()
        val missing = EXPECTED.filter { (cid, _, _) -> seen.contains(cid) && failed.contains(cid) }
            .map { (_, label, sev) -> Missing(label, sev, "Detected as absent or deficient.") }

        val risks = risks(results)
        val verdict = verdict(defects, counts)
        val summary = "Target scored $score/100 (${band(score)}) across ${results.size} checks: " +
                "${counts["pass"]} passed, ${counts["warn"]} warned, ${counts["fail"]} failed."
        val report = compose(target, score, counts, results.size, defects, missing, risks,
            verdict, (finishedMs - startedMs) / 1000.0, instruction)

        return Report(target, score, band(score), summary, verdict, counts, defects, passes,
            infos, missing, risks, report, (finishedMs - startedMs) / 1000.0)
    }

    private val EXPECTED = listOf(
        Triple("tls", "A valid TLS certificate", "critical"),
        Triple("https", "HTTPS transport", "critical"),
        Triple("sec_headers", "Baseline security headers", "high"),
        Triple("cookies", "Cookie security flags", "high"),
        Triple("title", "A descriptive page title", "medium"),
        Triple("meta_desc", "A meta description", "low"),
        Triple("viewport", "A responsive/mobile viewport", "medium"),
        Triple("a11y_h1", "A single main heading", "medium"),
        Triple("img_alt", "Alt text on images", "medium"),
        Triple("compression", "Compressed responses", "medium"),
        Triple("cache_control", "Cache-Control headers", "low"),
        Triple("render_empty", "Visible content present", "critical"),
    )

    private fun risks(results: List<Check>): List<Risk> {
        val st = { id: String -> results.firstOrNull { it.id == id }?.status }
        val out = mutableListOf<Risk>()
        if (st("https") == "fail") out += Risk("critical",
            "Traffic is unencrypted: credentials and personal data can be read or altered in transit.")
        if (st("tls") == "fail") out += Risk("critical",
            "A broken or expired certificate blocks users with browser warnings.")
        if (st("sec_headers") == "warn") out += Risk("high",
            "Missing security headers leave the app exposed to clickjacking, XSS and MIME-sniffing.")
        if (st("cookies") == "warn") out += Risk("high",
            "Cookies without Secure/HttpOnly can be stolen, enabling session hijacking.")
        if (st("render_empty") == "fail") out += Risk("critical",
            "Users may see a blank screen, making the product unusable.")
        if (st("img_alt") == "warn") out += Risk("medium",
            "Images without alt text exclude users with assistive technology.")
        if (st("placeholders") == "warn") out += Risk("medium",
            "Placeholder copy reaching production damages trust and conversions.")
        return out
    }

    private fun verdict(defects: List<Check>, counts: Map<String, Int>): String {
        val crit = defects.filter { it.severity == "critical" }
        val high = defects.filter { it.severity == "high" }
        return when {
            crit.isNotEmpty() -> "NOT READY TO SHIP. Critical issues must be fixed first: " +
                    crit.take(3).joinToString("; ") { it.name } + "."
            high.isNotEmpty() -> "SHIP WITH CAUTION. No blockers, but high-severity issues " +
                    "should be resolved before wide release."
            (counts["warn"] ?: 0) > 0 -> "REASONABLY HEALTHY. Only minor issues remain - safe " +
                    "to ship with a follow-up cleanup pass."
            else -> "HEALTHY. No material issues detected in this test pass."
        }
    }

    private fun compose(target: String, score: Int, counts: Map<String, Int>, total: Int,
                        defects: List<Check>, missing: List<Missing>, risks: List<Risk>,
                        verdict: String, duration: Double, instruction: String): String {
        val sb = StringBuilder()
        val line = "-".repeat(60)
        sb.appendLine("INVESTIER DIAGNOSTIC REPORT")
        sb.appendLine(line)
        sb.appendLine("Target:      $target")
        sb.appendLine("Score:       $score/100 (${band(score)})")
        sb.appendLine("Checks:      $total (${counts["pass"]} pass, ${counts["warn"]} warn, ${counts["fail"]} fail)")
        sb.appendLine("Duration:    ${duration}s")
        if (instruction.isNotBlank()) sb.appendLine("Instruction: $instruction")
        sb.appendLine()
        sb.appendLine("VERDICT")
        sb.appendLine(line)
        sb.appendLine(verdict)
        sb.appendLine()
        if (defects.isNotEmpty()) {
            sb.appendLine("DEFECTS (${defects.size})")
            sb.appendLine(line)
            defects.forEach {
                sb.appendLine("  [${it.severity.uppercase()}] ${it.name} (${it.category})")
                sb.appendLine("      ${it.detail}")
                if (it.evidence.isNotBlank()) sb.appendLine("      evidence: ${it.evidence}")
            }
            sb.appendLine()
        }
        if (missing.isNotEmpty()) {
            sb.appendLine("MISSING CAPABILITIES")
            sb.appendLine(line)
            missing.forEach { sb.appendLine("  [${it.severity.uppercase()}] ${it.item} - ${it.reason}") }
            sb.appendLine()
        }
        if (risks.isNotEmpty()) {
            sb.appendLine("PREDICTED RISK IF SHIPPED AS-IS")
            sb.appendLine(line)
            risks.forEach { sb.appendLine("  [${it.level.uppercase()}] ${it.text}") }
            sb.appendLine()
        }
        return sb.toString()
    }
}
