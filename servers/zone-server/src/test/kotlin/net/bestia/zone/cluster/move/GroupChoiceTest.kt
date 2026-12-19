package net.bestia.zone.cluster.move

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GroupChoiceTest {

  private val entities = mapOf(0 to 500, 7 to 300, 9 to 150, 12 to 50)

  @Test
  fun `the largest group that fits the share goes`() {
    assertEquals(7, GroupChoice.pick(entities, { true }, share = 0.33))
  }

  @Test
  fun `a group next to the other node goes before a larger one elsewhere`() {
    assertEquals(9, GroupChoice.pick(entities, { it == 9 || it == 12 }, share = 0.33))
  }

  @Test
  fun `the smallest group goes when it overshoots only a little`() {
    assertEquals(12, GroupChoice.pick(entities, { true }, share = 0.03))
  }

  @Test
  fun `nothing goes when every group is far too large, or the node has one group`() {
    assertNull(GroupChoice.pick(entities, { true }, share = 0.01))
    assertNull(GroupChoice.pick(mapOf(3 to 100), { true }, share = 0.5))
  }

  @Test
  fun `an empty group is not worth a move`() {
    assertNull(GroupChoice.pick(mapOf(1 to 0, 2 to 100), { true }, share = 0.1))
  }
}
