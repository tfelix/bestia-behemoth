package net.bestia.loadtest

import net.bestia.loadtest.play.ActivityCounters
import java.nio.file.Files
import java.time.Duration

fun main(args: Array<String>) {
  val options = LoadTestOptions.parse(args)
  val counters = FleetCounters()
  val fleet = BotFleet(options, counters)
  val zoneProcess = options.zonePid?.let(::ZoneProcess)
  val report = RampReport(heapIsAfterGc = zoneProcess != null)

  Runtime.getRuntime().addShutdownHook(Thread { fleet.stop() })
  report.printHeader()
  for (players in options.steps) {
    fleet.growTo(players)
    Thread.sleep(options.settle.toMillis())
    report.add(measure(players, options, counters, zoneProcess))
  }
  fleet.stop()
  report.printSummary()
  options.csv?.let(report::writeCsv)
}

private fun measure(
  players: Int,
  options: LoadTestOptions,
  counters: FleetCounters,
  zoneProcess: ZoneProcess?
): StepResult {
  val before = ZoneMetrics.scrape(options.metricsUrl)
  val bytesBefore = counters.bytesReceived.get()
  val activitiesBefore = counters.activities.snapshot()
  Thread.sleep(options.hold.toMillis())
  val after = ZoneMetrics.scrape(options.metricsUrl)
  val bytesAfter = counters.bytesReceived.get()
  val activitiesAfter = counters.activities.snapshot()

  options.metricsDump?.let { directory ->
    Files.createDirectories(directory)
    Files.writeString(directory.resolve("players-$players-start.prom"), before.text)
    Files.writeString(directory.resolve("players-$players-end.prom"), after.text)
  }

  zoneProcess?.collectGarbage()
  val memory = ZoneMetrics.scrape(options.metricsUrl)

  val total = "part" to "total"
  val ticks = after.sum(TICK_COUNT, total) - before.sum(TICK_COUNT, total)
  val tickSeconds = after.sum(TICK_SUM, total) - before.sum(TICK_SUM, total)
  val budgetSeconds = RampReport.TICK_BUDGET_MILLIS / 1000.0
  val ticksInBudget = after.bucket(TICK, budgetSeconds, total) - before.bucket(TICK, budgetSeconds, total)

  return StepResult(
    players = players,
    playing = counters.playing.get(),
    failed = counters.failed.get(),
    entities = after.sum("zone_entities").toLong(),
    tickMeanMillis = if (ticks > 0) tickSeconds / ticks * 1000 else 0.0,
    tickMaxMillis = after.sum("${TICK}_max", total) * 1000,
    ticksOverBudgetPercent = if (ticks > 0) (ticks - ticksInBudget) / ticks * 100 else 0.0,
    droppedSteps = (after.sum(DROPPED_STEPS) - before.sum(DROPPED_STEPS)).toLong(),
    cpuPercent = after.sum("process_cpu_usage") * 100,
    heapBytes = memory.sum("jvm_memory_used_bytes", "area" to "heap").toLong(),
    directBytes = memory.sum("jvm_buffer_memory_used_bytes", "id" to "direct").toLong(),
    residentBytes = zoneProcess?.residentBytes(),
    downstreamBytesPerSecond = (bytesAfter - bytesBefore) / seconds(options.hold),
    activities = ActivityCounters.difference(activitiesBefore, activitiesAfter)
  )
}

private fun seconds(duration: Duration): Double {
  return duration.toMillis() / 1000.0
}

private const val TICK = "zone_tick_duration_seconds"
private const val TICK_COUNT = "${TICK}_count"
private const val TICK_SUM = "${TICK}_sum"
private const val DROPPED_STEPS = "zone_tick_dropped_steps_total"
