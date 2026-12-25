package net.bestia.zone.config

import net.bestia.zone.ecs.core.UndeclaredAccess
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties(prefix = "world")
data class WorldRulesConfig(
  val tickRate: Int,
  val parallelSystems: Boolean = false,
  val logoutProtectionSeconds: Float = 20f,
  /** Share of its current EXP an entity forfeits when it dies. */
  val deathExpLossFraction: Float = 0.01f,
  /** Share of its maximum durability, in percent, each worn piece of a player-owned entity loses when it dies. */
  val deathWearPercent: Int = 10,
  /** Overkill, as a share of its maximum HP, that loses an owned bestia for good. Still to be balanced. */
  val bestiaLossOverkillShare: Float = 1f,
  /** Overkill, as a share of its maximum HP, that tears a wild bestia apart. A critical killing blow does so anyway. */
  val violentDeathOverkillShare: Float = 0.5f,
  /** Longest path one move message may carry. The client sends legs of at most 24 tiles. */
  val maxMovePathSteps: Int = 64,
  /** How long a dropped plain item lies on the ground before it is gone. Real time, not Bestia time. */
  val groundItemDespawnAfter: Duration = Duration.ofDays(7),
  /** The same for what a killed wild creature leaves behind. Shorter: most of it nobody ever wants. */
  val killLootDespawnAfter: Duration = Duration.ofDays(2),
  /** How long kill loot belongs to its killer alone, and cannot be damaged. */
  val lootProtectionSeconds: Float = 6f,
  /**
   * Sustained ceiling on move requests from one account, and how many it may bank against a flurry of
   * clicking. See [net.bestia.zone.control.MoveRequestRateLimit] for why a move request is worth limiting.
   */
  val moveRequestsPerSecond: Float = 10f,
  val moveRequestBurst: Float = 20f,
  /** Chat lines and invitations one account may send, see [net.bestia.zone.session.TalkRateLimit]. */
  val talkPerSecond: Float = 1f,
  val talkBurst: Float = 8f,
  val undeclaredAccess: UndeclaredAccess = UndeclaredAccess.OFF,
  /** The process ends when no tick has run for this long. Zero never ends it, for a debugger that stops the tick. */
  val endAfterStuckFor: Duration = Duration.ofMinutes(2),
)
