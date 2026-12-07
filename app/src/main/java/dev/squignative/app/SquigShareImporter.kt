package dev.squignative.app

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

data class SquigShareImportResult(
    val curves: List<ResponseCurve>,
    val missingNames: List<String>
)

object SquigShareImporter {
    internal const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024 // 2 MB per file
    internal const val MAX_AGGREGATE_BYTES = 8 * 1024 * 1024 // 8 MB total per import
    internal const val MAX_CURVES_PER_IMPORT = 16
    private const val MAX_REDIRECTS = 3

    internal fun isAllowedSquigHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "squig.link" || h.endsWith(".squig.link")
    }

    internal fun rigForDirectory(directory: String, host: String): Pair<RigFamily, String> {
        val cleanDir = directory.lowercase()
        val cleanHost = host.lowercase()
        return when {
            "5128" in cleanHost || "5128" in cleanDir -> RigFamily.BK_5128 to "B&K Type 5128"
            "data_hp" in cleanDir || "headphones" in cleanHost -> RigFamily.GRAS_OE to "GRAS Over-Ear (data_hp)"
            else -> RigFamily.IEC_711 to "IEC 60318-4 (711)"
        }
    }

    fun load(linkText: String): List<ResponseCurve> = loadWithReport(linkText).curves

    fun loadWithReport(linkText: String): SquigShareImportResult {
        val urlText = Regex("https?://[^\\s]+")
            .find(linkText.trim())?.value
            ?.trimEnd(')', ']', '}', '.', ',')
            ?: linkText.trim()
        val uri = runCatching { URI(urlText) }.getOrElse {
            throw IllegalArgumentException("The shared link is not a valid URL.")
        }
        val host = uri.host?.lowercase()
            ?: throw IllegalArgumentException("The shared link has no host.")
        if (uri.scheme != "https" || !(host == "squig.link" || host.endsWith(".squig.link"))) {
            throw IllegalArgumentException("Only HTTPS Squiglink share URLs are supported.")
        }

        val rawShare = uri.rawQuery.orEmpty()
            .split("&")
            .firstOrNull { it.startsWith("share=") }
            ?.substringAfter("=")
            ?: throw IllegalArgumentException("This URL does not contain a Squiglink share parameter.")
        val decoded = URLDecoder.decode(rawShare.replace("+", "%2B"), "UTF-8")
        val allNames = decoded.split(",").map { it.replace("_", " ").trim() }.filter { it.isNotEmpty() }
        if (allNames.isEmpty()) throw IllegalArgumentException("The share link contains no curves.")
        val names = allNames.take(MAX_CURVES_PER_IMPORT)

        val base = uri.scheme + "://" + uri.authority
        val imported = mutableListOf<ResponseCurve>()
        val missing = mutableListOf<String>()
        if (allNames.size > MAX_CURVES_PER_IMPORT) {
            missing.addAll(allNames.drop(MAX_CURVES_PER_IMPORT))
        }
        val remainingBytes = intArrayOf(MAX_AGGREGATE_BYTES)

        names.forEach { name ->
            if (name.contains("target", ignoreCase = true)) {
                val fetched = fetchFromDirectories(base, remainingBytes, name + ".txt")
                val points = fetched?.first?.let { ResponseParser.parse(it) }.orEmpty()
                if (fetched != null && points.size >= 2) {
                    val (rig, rigLbl) = rigForDirectory(fetched.second, host)
                    imported += ResponseCurve(
                        name = name,
                        kind = CurveKind.TARGET,
                        points = points,
                        source = "Squiglink ($rigLbl): $host",
                        rigFamily = rig,
                        rigLabel = rigLbl
                    )
                } else {
                    missing += name
                }
            } else {
                val leftFetched = fetchFromDirectories(base, remainingBytes, name + " L.txt")
                val rightFetched = fetchFromDirectories(base, remainingBytes, name + " R.txt")
                val left = leftFetched?.first?.let { ResponseParser.parse(it) }.orEmpty()
                val right = rightFetched?.first?.let { ResponseParser.parse(it) }.orEmpty()

                val averaged = if (left.size >= 2 && right.size >= 2) CurveMath.average(listOf(left, right)) else emptyList()
                if (averaged.size >= 2) {
                    val dir = leftFetched?.second ?: rightFetched?.second ?: "data/"
                    val (rig, rigLbl) = rigForDirectory(dir, host)
                    imported += ResponseCurve(
                        name = name,
                        kind = CurveKind.MEASUREMENT,
                        points = averaged,
                        source = "Squiglink ($rigLbl): $host",
                        leftPoints = left,
                        rightPoints = right,
                        channelMode = ChannelMode.AVG,
                        rigFamily = rig,
                        rigLabel = rigLbl
                    )
                } else if (left.size >= 2) {
                    val (rig, rigLbl) = rigForDirectory(leftFetched!!.second, host)
                    imported += ResponseCurve(
                        name = "$name · L",
                        kind = CurveKind.MEASUREMENT,
                        points = left,
                        source = "Squiglink ($rigLbl): $host",
                        leftPoints = left,
                        channelMode = ChannelMode.LEFT,
                        rigFamily = rig,
                        rigLabel = rigLbl
                    )
                } else if (right.size >= 2) {
                    val (rig, rigLbl) = rigForDirectory(rightFetched!!.second, host)
                    imported += ResponseCurve(
                        name = "$name · R",
                        kind = CurveKind.MEASUREMENT,
                        points = right,
                        source = "Squiglink ($rigLbl): $host",
                        rightPoints = right,
                        channelMode = ChannelMode.RIGHT,
                        rigFamily = rig,
                        rigLabel = rigLbl
                    )
                } else {
                    val singleFetched = fetchFromDirectories(base, remainingBytes, name + ".txt")
                    val single = singleFetched?.first?.let { ResponseParser.parse(it) }.orEmpty()
                    if (singleFetched != null && single.size >= 2) {
                        val (rig, rigLbl) = rigForDirectory(singleFetched.second, host)
                        imported += ResponseCurve(
                            name = name,
                            kind = CurveKind.MEASUREMENT,
                            points = single,
                            source = "Squiglink ($rigLbl): $host",
                            rigFamily = rig,
                            rigLabel = rigLbl
                        )
                    } else {
                        missing += name
                    }
                }
            }
        }

        if (imported.isEmpty()) {
            throw IllegalStateException(
                "No curve files could be resolved from " + host +
                    ". This instance may use a non-standard data directory or require a private dataset."
            )
        }
        return SquigShareImportResult(imported, missing)
    }

    private fun fetchFromDirectories(base: String, remainingBytes: IntArray, filename: String): Pair<String, String>? {
        if (remainingBytes[0] <= 0) return null
        val encoded = filename.split("/").joinToString("/") {
            URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }
        val directories = listOf("data/", "data_hp/")
        for (directory in directories) {
            val result = fetch(base + "/" + directory + encoded, remainingBytes)
            if (result != null) return result to directory
        }
        return null
    }

    private fun fetch(urlText: String, remainingBytes: IntArray): String? {
        var currentUrl = urlText
        repeat(MAX_REDIRECTS + 1) {
            val uri = runCatching { URI(currentUrl) }.getOrNull() ?: return null
            if (uri.scheme != "https" || !isAllowedSquigHost(uri.host)) return null
            val connection = runCatching { URL(currentUrl).openConnection() as HttpURLConnection }.getOrNull()
                ?: return null
            try {
                connection.connectTimeout = 12_000
                connection.readTimeout = 18_000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", "SquigNative/0.3 Android")
                connection.setRequestProperty("Accept", "text/plain,*/*;q=0.8")
                val code = connection.responseCode
                if (code in 301..308) {
                    val loc = connection.getHeaderField("Location") ?: return null
                    currentUrl = runCatching { uri.resolve(loc).toString() }.getOrNull() ?: return null
                    return@repeat
                }
                if (code !in 200..299) return null
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                connection.inputStream.use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_RESPONSE_BYTES || total > remainingBytes[0]) return null
                        out.write(buf, 0, read)
                    }
                }
                remainingBytes[0] = (remainingBytes[0] - total).coerceAtLeast(0)
                return out.toString(Charsets.UTF_8.name())
            } catch (_: Exception) {
                return null
            } finally {
                connection.disconnect()
            }
        }
        return null
    }
}
