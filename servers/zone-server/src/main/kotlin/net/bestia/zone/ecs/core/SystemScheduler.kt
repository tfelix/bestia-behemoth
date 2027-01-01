package net.bestia.zone.ecs.core

import io.github.oshai.kotlinlogging.KotlinLogging
import java.util.Locale
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Owns the registered systems, decides which are due each tick, and executes
 * them respecting both their [Schedule] and their read/write conflicts.
 *
 * Systems are grouped into ordered *waves*. Systems within a wave are mutually
 * non-conflicting and may run in parallel (when [parallel] is enabled); waves
 * run sequentially. A system is always placed in a wave strictly later than any
 * conflicting system that comes before it in the [TickOrder], which preserves ordering for dependent
 * systems while still allowing independent ones to share a wave.
 *
 * @param spreadsUpkeep whether the periodic systems of [Phase.UPKEEP] start at different points of their period, so
 *   that dozens of them do not fall on one tick. Only that phase, because its systems look after state that lasts;
 *   in the others, such as an aura and the countdown of its effect, they count on running in the same tick.
 */
class SystemScheduler(
  private val parallel: Boolean = false,
  private val maxWindowNanos: Long = MAX_WINDOW_NANOS,
  private val spreadsUpkeep: Boolean = false,
) {

  // One thread runs an entry at a time, so volatile totals are enough for the reader on another thread.
  private class Entry(val system: System) : SystemStats {
    override val name: String get() = system.name
    override val phase: Phase get() = system.phase

    @Volatile override var runs = 0L
    @Volatile override var totalNanos = 0L
    @Volatile override var failures = 0L

    /** The longest update of the window in progress; only the thread that runs this entry touches it. */
    private var windowMax = 0L

    @Volatile override var maxNanosLastWindow = 0L

    fun noteDuration(nanos: Long) {
      if (nanos > windowMax) windowMax = nanos
    }

    fun rollWindow() {
      maxNanosLastWindow = windowMax
      windowMax = 0L
    }

    var tickCounter = 0

    /**
     * Progress towards the next firing. Deliberately *not* the same quantity as [sinceLastRun]: this one
     * keeps its sub-period remainder across firings so the cadence stays phase-locked to the schedule
     * rather than rounding up to a whole number of ticks each time.
     */
    var accumulator = -((system.schedule as? Schedule.EverySeconds)?.offsetSeconds ?: 0f)

    /** Time actually elapsed since this entry last ran, and therefore what [effectiveDelta] is taken from. */
    var sinceLastRun = 0f

    /** Real elapsed time since this entry last ran; what actually gets passed to [System.update]. */
    var effectiveDelta = 0f

    /** How long this entry's last run took, or 0 if it did not run on the most recent tick. */
    var lastNanos = 0L

    var consecutiveFailures = 0

    /** Set while the system pauses after [MAX_CONSECUTIVE_FAILURES] failures in a row. */
    @Volatile override var disabled = false

    /** What is left of that pause. */
    var pauseSeconds = 0f

    /** @return whether the system may run this tick */
    fun isActiveAfter(deltaTime: Float): Boolean {
      if (!disabled) return true

      pauseSeconds -= deltaTime
      if (pauseSeconds <= 0f) disabled = false

      return !disabled
    }
  }

  private val entries = ArrayList<Entry>()
  private var waves: List<List<Entry>> = emptyList()
  // Its own pool, so the world can tell a wave's threads apart and let them in while the tick thread waits.
  private val pool: ForkJoinPool? = if (parallel) {
    ForkJoinPool(Runtime.getRuntime().availableProcessors(), { pool -> WaveWorker(pool) }, null, false)
  } else {
    null
  }

  private val running = ThreadLocal<System?>()

  /** Wall time spent running each phase's waves since start, indexed by [Phase.ordinal]. One writer, the tick thread. */
  private val phaseTotals = AtomicLongArray(Phase.entries.size)

  private var windowStartedAt = java.lang.System.nanoTime()

  val systemCount: Int get() = entries.size

  /**
   * Wall time all of [phase]'s waves have taken since start. What is left of the scheduler's own total after
   * these is the cost of deciding what is due, which is not in any system's own timer.
   */
  fun phaseNanos(phase: Phase): Long {
    return phaseTotals.get(phase.ordinal)
  }

  /** The system whose update the calling thread is in, or null outside of one. */
  fun runningSystem(): System? {
    return running.get()
  }

  /** One line per system, in the order they run: phase, wave, name and schedule. */
  fun describe(): String {
    return waves.withIndex().joinToString("\n") { (index, wave) ->
      wave.joinToString("\n") { " - ${it.system.phase} wave ${index + 1}: ${it.system.name} [${it.system.schedule}]" }
    }
  }

  /** Every registered system with its running totals, in the order they run. */
  fun stats(): List<SystemStats> {
    return entries.toList()
  }

  /** Number of parallel waves; exposed for testing/introspection. */
  val waveCount: Int get() = waves.size

  fun register(system: System) {
    registerAll(listOf(system))
  }

  fun registerAll(systems: Iterable<System>) {
    systems.forEach { entries.add(Entry(it)) }

    val order = TickOrder.of(entries.map { it.system })
    entries.sortBy { entry -> order.indexOfFirst { it === entry.system } }
    if (spreadsUpkeep) spreadUpkeep()
    recomputeWaves()
  }

  /** Each gets a head start rather than a delay, so none runs later than its period after a boot. */
  private fun spreadUpkeep() {
    entries
      .filter { it.runs == 0L && it.system.phase == Phase.UPKEEP }
      .mapNotNull { entry -> (entry.system.schedule as? Schedule.EverySeconds)?.let { entry to it } }
      .filter { (_, schedule) -> schedule.offsetSeconds == 0f && schedule.seconds >= SHORTEST_SPREAD_SECONDS }
      .forEachIndexed { index, (entry, schedule) ->
        entry.accumulator = schedule.seconds * ((index * GOLDEN_RATIO) % 1.0).toFloat()
      }
  }

  fun tick(world: World, deltaTime: Float) {
    // Cleared before due-ness rather than after the run, so a system that did not run this tick reports
    // nothing rather than whatever it cost the last time it did - which is what makes a slow-tick warning
    // about *this* tick.
    for (e in entries) e.lastNanos = 0L

    val now = java.lang.System.nanoTime()
    if (now - windowStartedAt >= maxWindowNanos) {
      for (e in entries) e.rollWindow()
      windowStartedAt = now
    }

    // Evaluate due-ness exactly once per entry (this mutates cadence counters).
    val due = HashSet<Entry>()
    for (e in entries) {
      if (e.isActiveAfter(deltaTime) && isDue(e, deltaTime)) due.add(e)
    }
    if (due.isEmpty()) return

    for (wave in waves) {
      val toRun = wave.filter { it in due }
      if (toRun.isEmpty()) continue

      val waveStarted = java.lang.System.nanoTime()
      if (pool == null || toRun.size == 1) {
        toRun.forEach { it.run(world) }
      } else {
        // Run this wave's systems concurrently and wait for completion before
        // advancing to the next (dependent) wave.
        pool.submit {
          toRun.parallelStream().forEach { it.run(world) }
        }.get()
      }
      // A wave never spans phases, see recomputeWaves.
      phaseTotals.addAndGet(toRun[0].system.phase.ordinal, java.lang.System.nanoTime() - waveStarted)
    }
  }

  /**
   * Runs one system and records what it cost. A failure is contained here, so the systems after it, the
   * deferred changes and the client sync still happen on this tick.
   *
   * `java.lang.System` spelled out because [System] in this package is the ECS one, and the shorter spelling
   * silently resolves to it.
   */
  private fun Entry.run(world: World) {
    val started = java.lang.System.nanoTime()
    running.set(system)

    try {
      system.update(world, effectiveDelta)
      consecutiveFailures = 0
    } catch (e: Throwable) {
      if (e.isFatal()) throw e
      recordFailure(e)
    } finally {
      running.remove()
      val elapsed = java.lang.System.nanoTime() - started
      lastNanos = elapsed
      totalNanos += elapsed
      runs++
      noteDuration(elapsed)
    }
  }

  /**
   * A system that keeps failing would fill the log every tick, so it pauses. What it failed on may be gone after
   * that: one broken entity must not take, say, all movement from the world until the next restart.
   */
  private fun Entry.recordFailure(e: Throwable) {
    failures++
    consecutiveFailures++

    if (consecutiveFailures < MAX_CONSECUTIVE_FAILURES) {
      LOG.error(e) { "System ${system.name} failed; the tick goes on without it" }
      return
    }

    disabled = true
    pauseSeconds = PAUSE_SECONDS
    LOG.error(e) { "System ${system.name} failed $consecutiveFailures times in a row and pauses for $PAUSE_SECONDS s" }
  }

  /**
   * What the systems that ran on the most recent tick cost, slowest first.
   *
   * Exists for one line of log: `ZoneEngine` prints this when a tick overruns its budget. Without it an
   * overrunning tick is only visible as everything downstream of it going slowly - streaming budgets are all
   * per tick, so a login that should take three seconds silently takes eight and looks like a network fault.
   */
  fun lastTickBreakdown(limit: Int): String = entries
    .filter { it.lastNanos > 0L }
    .sortedByDescending { it.lastNanos }
    .take(limit)
    .joinToString(", ") { String.format(Locale.ROOT, "%s %.1fms", it.system.name, it.lastNanos / 1_000_000.0) }

  /**
   * Determines whether [e] runs this tick. For schedules that skip ticks, [Entry.effectiveDelta] is
   * set to the real elapsed time accumulated since the entry last ran (not just this tick's
   * [deltaTime]), so systems that integrate over time (countdowns, decay, etc.) stay correct
   * regardless of how often they're scheduled to run.
   *
   * ### Why [Schedule.EverySeconds] needs two counters
   *
   * Because the cadence and the reported delta want different arithmetic, and one accumulator cannot serve
   * both. Keeping the sub-period remainder in [Entry.accumulator] is what stops the period rounding up to a
   * whole number of ticks - a 0.25 s schedule on a 0.03 s tick would otherwise fire every 0.27 s and run 8%
   * slow. But a remainder carried forward is then counted a *second* time in the next firing's delta, which
   * is why the elapsed time handed to the system lives in [Entry.sinceLastRun] and is reset outright.
   *
   * The modulo rather than a subtraction covers the overdue case. A tick longer than the whole period - a
   * lag spike, or a coarsely stepped test - leaves the accumulator still above the threshold after one
   * subtraction, and the entry would then fire on every subsequent tick forever, permanently convinced it
   * was behind. Missed periods are dropped rather than queued up to be made good on.
   */
  private fun isDue(e: Entry, deltaTime: Float): Boolean = when (val s = e.system.schedule) {
    is Schedule.EveryTick -> {
      e.effectiveDelta = deltaTime
      true
    }

    is Schedule.EveryTicks -> {
      e.tickCounter++
      e.accumulator += deltaTime
      if (e.tickCounter >= s.n) {
        e.tickCounter = 0
        e.effectiveDelta = e.accumulator
        e.accumulator = 0f
        true
      } else false
    }

    // Two counters, and a modulo rather than a subtraction. See this function's KDoc; neither is arbitrary.
    is Schedule.EverySeconds -> {
      e.accumulator += deltaTime
      e.sinceLastRun += deltaTime
      if (e.accumulator >= s.seconds) {
        e.effectiveDelta = e.sinceLastRun
        e.sinceLastRun = 0f
        e.accumulator %= s.seconds
        true
      } else false
    }
  }

  private fun recomputeWaves() {
    val waveIndexOf = HashMap<Entry, Int>()
    val result = ArrayList<MutableList<Entry>>()
    var phase: Phase? = null
    var phaseStart = 0

    for (e in entries) {
      // Entries are in tick order, so a new phase starts a new wave: phases never share one.
      if (e.system.phase != phase) {
        phase = e.system.phase
        phaseStart = result.size
      }

      var minWave = phaseStart
      for ((other, w) in waveIndexOf) {
        if (TickOrder.conflicts(other.system, e.system) || TickOrder.runsAfter(e.system, other.system)) {
          minWave = maxOf(minWave, w + 1)
        }
      }
      while (result.size <= minWave) result.add(mutableListOf())
      result[minWave].add(e)
      waveIndexOf[e] = minWave
    }

    waves = result.filter { it.isNotEmpty() }
  }


  companion object {
    private val LOG = KotlinLogging.logger { }

    const val MAX_CONSECUTIVE_FAILURES = 5
    const val PAUSE_SECONDS = 60f

    /** A shorter period has too few ticks to spread anything over. */
    private const val SHORTEST_SPREAD_SECONDS = 1f

    /** Multiples of it, without their whole part, lie evenly between 0 and 1 for any number of systems. */
    private const val GOLDEN_RATIO = 0.6180339887498949

    /** How long a [SystemStats.maxNanosLastWindow] window is: twice a scrape every five seconds, so none is missed. */
    val MAX_WINDOW_NANOS = TimeUnit.SECONDS.toNanos(10)
  }
}
