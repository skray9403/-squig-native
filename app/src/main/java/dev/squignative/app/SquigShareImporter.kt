package dev.squignative.app

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

object SquigShareImporter {
    fun load(linkText: String): List<ResponseCurve> {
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
        val names = decoded.split(",").map { it.replace("_", " ").trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) throw IllegalArgumentException("The share link contains no curves.")

        val base = uri.scheme + "://" + uri.authority
        val imported = mutableListOf<ResponseCurve>()
        val missing = mutableListOf<String>()

        names.forEach { name ->
            if (name.contains("target", ignoreCase = true)) {
                val body = fetchFromDirectories(base, name + ".txt")
                val points = body?.let { ResponseParser.parse(it) }.orEmpty()
                if (points.size >= 2) {
                    imported += ResponseCurve(
                        name = name,
                        kind = CurveKind.TARGET,
                        points = points,
                        source = "Squiglink: " + host
                    )
                } else {
                    missing += name
                }
            } else {
                val leftText = fetchFromDirectories(base, name + " L.txt")
                val rightText = fetchFromDirectories(base, name + " R.txt")
                val left = leftText?.let { ResponseParser.parse(it) }.orEmpty()
                val right = rightText?.let { ResponseParser.parse(it) }.orEmpty()

                if (left.size >= 2) {
                    imported += ResponseCurve(
                        name = name + " · L",
                        kind = CurveKind.MEASUREMENT,
                        points = left,
                        source = "Squiglink: " + host
                    )
                }
                if (right.size >= 2) {
                    imported += ResponseCurve(
                        name = name + " · R",
                        kind = CurveKind.MEASUREMENT,
                        points = right,
                        source = "Squiglink: " + host
                    )
                }

                if (left.size < 2 && right.size < 2) {
                    val single = fetchFromDirectories(base, name + ".txt")
                        ?.let { ResponseParser.parse(it) }.orEmpty()
                    if (single.size >= 2) {
                        imported += ResponseCurve(
                            name = name,
                            kind = CurveKind.MEASUREMENT,
                            points = single,
                            source = "Squiglink: " + host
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
        return imported
    }

    private fun fetchFromDirectories(base: String, filename: String): String? {
        val encoded = filename.split("/").joinToString("/") {
            URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }
        val directories = listOf("data/", "data_hp/")
        for (directory in directories) {
            val result = fetch(base + "/" + directory + encoded)
            if (result != null) return result
        }
        return null
    }

    private fun fetch(urlText: String): String? {
        val connection = runCatching { URL(urlText).openConnection() as HttpURLConnection }.getOrNull()
            ?: return null
        return try {
            connection.connectTimeout = 12_000
            connection.readTimeout = 18_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "SquigNative/0.1 Android")
            connection.setRequestProperty("Accept", "text/plain,*/*;q=0.8")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (body.length > 2_000_000 || body.trimStart().startsWith("<!DOCTYPE", true) ||
                body.trimStart().startsWith("<html", true)) null else body
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
