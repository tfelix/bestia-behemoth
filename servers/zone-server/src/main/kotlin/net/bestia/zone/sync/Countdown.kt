package net.bestia.zone.sync


/**
 * A countdown the client draws as a filling bar - a cast, a craft, anything that runs for a fixed
 * time and then either resolves or is interrupted.
 *
 * ### Why the countdown and the sync run at different rates
 *
 * [countdown] is driven every tick so a bar resolves on the tick it actually elapses, but it only
 * dirties every [syncIntervalSeconds]. Dirtying per tick meant 20 broadcasts a second per casting
 * entity to everyone in range, for a number the client already counts down itself - the sync is a
 * drift correction, not the source of the animation.
 *
 * Throttling the *system* instead (the way [net.bestia.zone.logout.ecs.LogoutSystem] does) would tie
 * resolution granularity to the send rate, and a 1.5s cast resolving at 2.0s is not acceptable in
 * combat. Hence the accumulator here, for the same reason
 * [net.bestia.zone.battle.ecs.effects.AreaEffect] carries its own.
 */
abstract class Countdown(
  remainingSeconds: Float
) : DirtyableComponent() {

  var remainingSeconds: Float = remainingSeconds
    private set

  private var sinceLastSync = 0f

  /**
   * Seconds between two drift corrections. A bar the player is watching in combat wants the default;
   * one that only reports "still busy" can beat slower, which is why a subclass may raise it.
   */
  protected open val syncIntervalSeconds: Float get() = SYNC_INTERVAL_SECONDS

  open fun countdown(deltaTime: Float) {
    remainingSeconds -= deltaTime
    sinceLastSync += deltaTime

    // Deliberately not once it has elapsed. The removal that follows on this same tick is what ends
    // the bar, and a heartbeat carrying a remaining of 0 makes the client hide it a beat early.
    if (sinceLastSync >= syncIntervalSeconds && !hasElapsed()) {
      // Carried rather than reset, for the reason SystemScheduler.isDue documents: a system scheduled
      // at exactly this interval (LogoutSystem) is handed deltas that alternate just over and just
      // under it, and discarding the remainder would halve its sync rate. The modulo also drops -
      // rather than queues - the periods a lag spike swallowed. markDirty clears the accumulator, so
      // the remainder is put back after it.
      val carried = sinceLastSync % syncIntervalSeconds
      markDirty()
      sinceLastSync = carried
    }
  }

  /**
   * Also restarts the interval: a forced resync is a sync, so the next heartbeat is a full interval
   * away rather than however much of one happened to be left.
   */
  override fun markDirty() {
    super.markDirty()
    sinceLastSync = 0f
  }

  fun hasElapsed(): Boolean {
    return remainingSeconds <= ELAPSED_TOLERANCE_SECONDS
  }

  companion object {
    /** Summing tick lengths as floats leaves a sliver of a second over, which would cost a whole tick more. */
    private const val ELAPSED_TOLERANCE_SECONDS = 0.001f

    /**
     * Doubles as the worst case before a bystander who walks into range mid-cast sees the bar: the
     * snapshot they get on arrival carries the remaining seconds, but a bar that started while they were
     * already watching is only refreshed by the next heartbeat.
     */
    const val SYNC_INTERVAL_SECONDS = 1f
  }
}
