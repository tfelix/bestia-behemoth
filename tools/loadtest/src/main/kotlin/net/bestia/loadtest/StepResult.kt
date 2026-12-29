package net.bestia.loadtest

/** What one held player count cost the zone. Bytes are absolute; the report turns them into per-player cost. */
data class StepResult(
  val players: Int,
  val playing: Int,
  val failed: Int,
  val entities: Long,
  val tickMeanMillis: Double,
  val tickMaxMillis: Double,
  val ticksOverBudgetPercent: Double,
  val droppedSteps: Long,
  val cpuPercent: Double,
  val heapBytes: Long,
  val directBytes: Long,
  val residentBytes: Long?,
  val downstreamBytesPerSecond: Double,
  /** What the bots did in the measured time, by name. */
  val activities: Map<String, Long> = emptyMap()
)
