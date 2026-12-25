package net.bestia.zone.metrics

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Prometheus scrapes the zone over plain HTTP, though the zone runs no web server. */
class PrometheusEndpointTest {

  private val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
  private val endpoints = mutableListOf<PrometheusEndpoint>()
  private val http = HttpClient.newHttpClient()
  private var now = 0L
  private val pulse = TickPulse { now }

  @AfterEach
  fun stop() {
    endpoints.forEach { it.stop() }
  }

  @Test
  fun `a scrape returns the zone's meters`() {
    registry.counter("zone.test.scrapes").increment()
    val port = start(MetricsProperties(port = 0)).port!!

    val response = get(port, "/metrics")

    assertEquals(200, response.statusCode())
    assertTrue(response.body().contains("zone_test_scrapes_total 1.0"), response.body())
  }

  @Test
  fun `the health check fails while the tick is stuck`() {
    val port = start(MetricsProperties(port = 0)).port!!
    assertEquals(200, get(port, "/-/ticking").statusCode(), "a world still being loaded has no tick yet")

    pulse.beat()
    now += TickPulse.STUCK_AFTER.toNanos()
    assertEquals(503, get(port, "/-/ticking").statusCode())

    pulse.beat()
    assertEquals(200, get(port, "/-/ticking").statusCode())
  }

  @Test
  fun `any other path is not found`() {
    val port = start(MetricsProperties(port = 0)).port!!

    assertEquals(404, get(port, "/-/other").statusCode())
  }

  @Test
  fun `a negative port serves nothing`() {
    assertNull(start(MetricsProperties(port = -1)).port)
  }

  private fun start(properties: MetricsProperties): PrometheusEndpoint {
    return PrometheusEndpoint(registry, properties, pulse).also { endpoints += it }
  }

  private fun get(port: Int, path: String): HttpResponse<String> {
    val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$path")).build()
    return http.send(request, HttpResponse.BodyHandlers.ofString())
  }
}
