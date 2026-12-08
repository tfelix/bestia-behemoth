package net.bestia.loadtest

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** One scrape of the zone's Prometheus endpoint. */
class ZoneMetrics private constructor(private val samples: List<Sample>, val text: String) {

  private class Sample(val name: String, val labels: Map<String, String>, val value: Double)

  /** The sum over every series of [name] that carries all of [labels]; 0 when there is none. */
  fun sum(name: String, vararg labels: Pair<String, String>): Double {
    return samples
      .filter { sample -> sample.name == name && labels.all { sample.labels[it.first] == it.second } }
      .sumOf { it.value }
  }

  /** The cumulative count of the histogram bucket of [name] whose upper bound is [upperBound]. */
  fun bucket(name: String, upperBound: Double, vararg labels: Pair<String, String>): Double {
    return samples
      .filter { sample -> sample.name == "${name}_bucket" && labels.all { sample.labels[it.first] == it.second } }
      .filter { it.labels["le"]?.toDoubleOrNull()?.let { le -> Math.abs(le - upperBound) < 1e-9 } == true }
      .sumOf { it.value }
  }

  companion object {
    private val http = HttpClient.newHttpClient()
    private val LINE = Regex("""^([a-zA-Z_:][a-zA-Z0-9_:]*)(?:\{(.*)})?\s+(\S+)""")
    private val LABEL = Regex("""([a-zA-Z_][a-zA-Z0-9_]*)="((?:[^"\\]|\\.)*)"""")

    fun scrape(url: URI): ZoneMetrics {
      val body = http.send(HttpRequest.newBuilder(url).build(), HttpResponse.BodyHandlers.ofString()).body()
      return parse(body)
    }

    /** Reads the Prometheus text format. */
    fun parse(text: String): ZoneMetrics {
      return ZoneMetrics(
        text.lineSequence().filterNot { it.startsWith("#") }.mapNotNull(::parseLine).toList(),
        text
      )
    }

    private fun parseLine(line: String): Sample? {
      val match = LINE.find(line) ?: return null
      val value = match.groupValues[3].toDoubleOrNull() ?: return null
      val labels = LABEL.findAll(match.groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] }
      return Sample(match.groupValues[1], labels, value)
    }
  }
}
