package net.bestia.zone.metrics

import com.sun.net.httpserver.HttpExchange
import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import io.prometheus.metrics.exporter.httpserver.HTTPServer
import jakarta.annotation.PreDestroy
import org.springframework.stereotype.Component
import java.net.HttpURLConnection

/**
 * Serves the meters to Prometheus on `/metrics`, and the health check on [TICKING_PATH]: 503 while the world stands
 * still. The library's own `/-/healthy` answers as long as the process lives. The zone runs no Spring web server, so
 * this is the Prometheus client's own exporter, a JDK HTTP server on a few threads of its own.
 *
 * Started with the context rather than when it is ready, so a scrape already sees a world being generated.
 *
 * The registry is optional because `@SpringBootTest` switches Prometheus export off; the tests serve nothing.
 */
@Component
class PrometheusEndpoint(
  registry: PrometheusMeterRegistry?,
  properties: MetricsProperties,
  private val pulse: TickPulse,
) {

  private val server: HTTPServer? = if (properties.port < 0) {
    null
  } else {
    checkNotNull(registry) { "metrics.port is set, but Prometheus export is off, so there is nothing to serve" }

    HTTPServer.builder()
      .hostname(properties.address)
      .port(properties.port)
      .registry(registry.prometheusRegistry)
      .defaultHandler(::answerOther)
      .buildAndStart()
      .also { LOG.info { "Serving metrics on ${properties.address}:${it.port}" } }
  }

  /** The port it listens on, or null when it serves nothing. */
  val port: Int?
    get() {
      return server?.port
    }

  private fun answerOther(exchange: HttpExchange) {
    val status = when {
      exchange.requestURI.path != TICKING_PATH -> HttpURLConnection.HTTP_NOT_FOUND
      pulse.isStuck() -> HttpURLConnection.HTTP_UNAVAILABLE
      else -> HttpURLConnection.HTTP_OK
    }

    exchange.use { it.sendResponseHeaders(status, NO_BODY) }
  }

  @PreDestroy
  fun stop() {
    server?.close()
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private const val NO_BODY = -1L
    const val TICKING_PATH = "/-/ticking"
  }
}
