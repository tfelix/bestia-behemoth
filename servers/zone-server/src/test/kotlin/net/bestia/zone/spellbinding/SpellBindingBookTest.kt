package net.bestia.zone.spellbinding

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.geometry.Vec3L
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class SpellBindingBookTest {

  private val book = SpellBindingBook()

  @Test
  fun `forgetting the ground of a cell keeps the bindings elsewhere and those on items`() {
    val leaving = SpellBindingBook.Entry(bound(1), glyphId = 10L, position = HERE)
    val staying = SpellBindingBook.Entry(bound(2), glyphId = 11L, position = THERE)
    val onItem = SpellBindingBook.Entry(bound(3), itemUniqueId = 77L)
    listOf(leaving, staying, onItem).forEach(book::add)

    book.forgetOnGround { it == HERE }

    assertEquals(listOf(staying, onItem), book.of(MASTER))
    assertNotNull(book.byItem(77L))
  }

  private fun bound(id: Long): BoundSpell {
    return mockk {
      every { this@mockk.id } returns id
      every { owner.masterId } returns MASTER
      every { boundAt } returns Instant.ofEpochSecond(id)
    }
  }

  private companion object {
    const val MASTER = 5L
    val HERE = Vec3L(10, 10, 0)
    val THERE = Vec3L(5_000, 10, 0)
  }
}
