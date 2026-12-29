package net.bestia.loadtest

import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

class RampReport(private val heapIsAfterGc: Boolean) {

  private val rows = ArrayList<StepResult>()

  fun add(row: StepResult) {
    rows.add(row)
    println(format(row))
  }

  fun printHeader() {
    println(COLUMNS.joinToString(" | ", "| ", " |"))
    println(COLUMNS.joinToString(" | ", "| ", " |") { "---" })
  }

  fun printSummary() {
    val heapKind = if (heapIsAfterGc) "after a forced GC" else "NOT after a GC, so an upper bound"
    rows.filter { it.activities.isNotEmpty() }.forEach { row ->
      println()
      println("What ${row.players} players did in the measured time:")
      row.activities.forEach { (what, count) -> println("  $count  $what") }
    }
    println()
    println("Heap is read $heapKind. Per-player values are the difference to the first step.")
    val firstOverBudget = rows.firstOrNull { it.ticksOverBudgetPercent >= OVER_BUDGET_LIMIT_PERCENT }
    if (firstOverBudget == null) {
      println("No step had $OVER_BUDGET_LIMIT_PERCENT % of its ticks over the $TICK_BUDGET_MILLIS ms budget.")
    } else {
      println("First step with $OVER_BUDGET_LIMIT_PERCENT % of ticks over budget: ${firstOverBudget.players} players.")
    }
  }

  fun writeCsv(path: Path) {
    val lines = listOf(COLUMNS.joinToString(",")) + rows.map { cells(it).joinToString(",") }
    Files.write(path, lines)
  }

  private fun format(row: StepResult): String {
    return cells(row).joinToString(" | ", "| ", " |")
  }

  private fun cells(row: StepResult): List<String> {
    val baseline = rows.first()
    val extraPlayers = row.playing - baseline.playing
    return listOf(
      row.players.toString(),
      row.playing.toString(),
      row.failed.toString(),
      row.entities.toString(),
      decimal(row.tickMeanMillis),
      decimal(row.tickMaxMillis),
      decimal(row.ticksOverBudgetPercent),
      row.droppedSteps.toString(),
      decimal(row.cpuPercent),
      megabytes(row.heapBytes),
      megabytes(row.directBytes),
      row.residentBytes?.let(::megabytes) ?: "",
      perPlayerKilobytes(row.heapBytes - baseline.heapBytes, extraPlayers),
      row.residentBytes?.let { perPlayerKilobytes(it - (baseline.residentBytes ?: it), extraPlayers) } ?: "",
      if (row.playing > 0) decimal(row.downstreamBytesPerSecond / row.playing / 1024) else ""
    )
  }

  private fun perPlayerKilobytes(bytes: Long, players: Int): String {
    return if (players > 0) decimal(bytes.toDouble() / players / 1024) else ""
  }

  private fun megabytes(bytes: Long): String {
    return decimal(bytes / 1024.0 / 1024.0)
  }

  private fun decimal(value: Double): String {
    return String.format(Locale.ROOT, "%.1f", value)
  }

  companion object {
    const val TICK_BUDGET_MILLIS = 50
    private const val OVER_BUDGET_LIMIT_PERCENT = 1.0

    private val COLUMNS = listOf(
      "players", "playing", "failed", "entities", "tick mean ms", "tick max ms", "ticks over budget %",
      "dropped steps", "cpu %", "heap MB", "direct MB", "rss MB", "heap kB/player", "rss kB/player",
      "down kB/s/player"
    )
  }
}
