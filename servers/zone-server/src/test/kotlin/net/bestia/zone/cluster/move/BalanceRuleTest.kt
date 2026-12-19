package net.bestia.zone.cluster.move

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class BalanceRuleTest {

  private var now = 0L
  private val rule = BalanceRule(BalancerConfig(rounds = 3, rest = Duration.ofMinutes(10))) { now }

  private val busy = NodeLoad(1, tickShare = 0.9, heapShare = 0.5, cells = 100, takesCells = true)
  private val idle = NodeLoad(2, tickShare = 0.3, heapShare = 0.3, cells = 10, takesCells = true)

  @Test
  fun `ground moves only after the same two nodes stood out for three looks`() {
    assertNull(rule.look(listOf(busy, idle)))
    assertNull(rule.look(listOf(busy, idle)))

    val move = assertNotNull(rule.look(listOf(busy, idle)))

    assertEquals(1, move.from)
    assertEquals(2, move.to)
    assertEquals(0.333, move.share, 0.001)
  }

  @Test
  fun `one calm look starts the count again`() {
    rule.look(listOf(busy, idle))
    rule.look(listOf(busy, idle))
    rule.look(listOf(NodeLoad(1, 0.4, 0.5, 100, true), idle))

    assertNull(rule.look(listOf(busy, idle)))
    assertNull(rule.look(listOf(busy, idle)))
    assertNotNull(rule.look(listOf(busy, idle)))
  }

  @Test
  fun `after a move nothing moves until the rest is over`() {
    repeat(3) { rule.look(listOf(busy, idle)) }

    repeat(5) { assertNull(rule.look(listOf(busy, idle))) }

    now += Duration.ofMinutes(11).toNanos()
    assertNotNull(rule.look(listOf(busy, idle)))
  }

  @Test
  fun `a node that takes no cells or has a full heap gets nothing`() {
    val booting = NodeLoad(2, 0.0, 0.1, 0, takesCells = false)
    val full = NodeLoad(3, 0.1, 0.9, 5, takesCells = true)

    repeat(5) { assertNull(rule.look(listOf(busy, booting, full))) }
  }

  @Test
  fun `a small difference moves nothing`() {
    val nearlyAsBusy = NodeLoad(2, 0.8, 0.3, 50, true)

    repeat(5) { assertNull(rule.look(listOf(busy, nearlyAsBusy))) }
  }
}
