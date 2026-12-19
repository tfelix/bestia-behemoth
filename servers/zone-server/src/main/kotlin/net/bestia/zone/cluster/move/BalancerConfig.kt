package net.bestia.zone.cluster.move

import java.time.Duration

/**
 * @property enabled off by default: ground moves only when an operator moves it
 * @property startAbove the busiest node must spend more than this share of its tick budget
 * @property gap how much more of its tick budget the busiest node spends than the idlest, at least
 * @property rounds how many looks in a row must agree before ground moves, so one slow minute moves nothing
 * @property rest the time after a move in which no ground moves, so the nodes' load settles first
 * @property fullHeap a node above this share of its heap gets no more ground
 */
data class BalancerConfig(
  val enabled: Boolean = false,
  val startAbove: Double = 0.6,
  val gap: Double = 0.25,
  val rounds: Int = 3,
  val rest: Duration = Duration.ofMinutes(10),
  val fullHeap: Double = 0.8,
)
