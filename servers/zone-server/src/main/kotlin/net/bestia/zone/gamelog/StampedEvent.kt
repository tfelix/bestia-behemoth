package net.bestia.zone.gamelog

import java.time.Instant

/** An [event] with where and when it happened filled in. [day] counts the game days of the world. */
data class StampedEvent(
  val event: GameEvent,
  val worldId: Long,
  val happenedAt: Instant,
  val day: Long,
)
