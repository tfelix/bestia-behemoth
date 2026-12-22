package net.bestia.zone.metrics

import io.micrometer.core.instrument.FunctionCounter
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.MeterBinder
import net.bestia.zone.gamelog.GameLogWriter
import org.springframework.stereotype.Component

/** Whether the game log keeps up. A dropped event is a gap in what a GM can follow up later. */
@Component
class GameLogMeters(private val writer: GameLogWriter) : MeterBinder {

  override fun bindTo(registry: MeterRegistry) {
    Gauge.builder("zone.gamelog.waiting", writer) { it.waiting.toDouble() }
      .description("Events in memory that are not in the database yet")
      .register(registry)
    FunctionCounter.builder("zone.gamelog.events", writer) { it.writtenEvents.toDouble() }
      .tag("result", "written")
      .description("Events of the game log written, or dropped because the queue was full or the database refused them")
      .register(registry)
    FunctionCounter.builder("zone.gamelog.events", writer) { it.droppedEvents.toDouble() }
      .tag("result", "dropped")
      .description("Events of the game log written, or dropped because the queue was full or the database refused them")
      .register(registry)
  }
}
