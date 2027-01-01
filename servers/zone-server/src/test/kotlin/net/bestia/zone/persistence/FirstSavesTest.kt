package net.bestia.zone.persistence

import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

class FirstSavesTest {

  private var now = 0L
  private val sut = FirstSaves { now }

  @Test
  fun `a new entity is due once it has existed for a while, and only once`() {
    sut.expect(1L)
    now = TimeUnit.SECONDS.toNanos(FirstSaves.DELAY_SECONDS - 1)
    sut.expect(2L)
    assertEquals(emptyList(), sut.takeDue())

    now = TimeUnit.SECONDS.toNanos(FirstSaves.DELAY_SECONDS)

    assertEquals(listOf(1L), sut.takeDue())
    assertEquals(emptyList(), sut.takeDue())
  }
}
