package net.bestia.login.metrics

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class InfoMetersTest {

  @Test
  fun `the info gauge carries the version`() {
    val registry = SimpleMeterRegistry()

    InfoMeters("1.2.3").bindTo(registry)

    assertEquals(1.0, registry.get("login.info").tag("version", "1.2.3").gauge().value())
  }
}
