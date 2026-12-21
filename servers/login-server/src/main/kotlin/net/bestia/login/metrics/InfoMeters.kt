package net.bestia.login.metrics

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.MeterBinder
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

/** Which release this server runs, as the zone's `zone.info` says for the zone. */
@Component
class InfoMeters(
  @Value("\${login.version}") private val version: String,
) : MeterBinder {

  override fun bindTo(registry: MeterRegistry) {
    Gauge.builder("login.info", this) { 1.0 }
      .tag("version", version)
      .description("Always 1; the version this server runs, in its tag")
      .register(registry)
  }
}
