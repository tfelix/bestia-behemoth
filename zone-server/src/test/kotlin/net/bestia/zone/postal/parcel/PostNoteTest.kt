package net.bestia.zone.postal.parcel

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PostNoteTest {

  @Test
  fun `the note fee is 1,5 percent rounded up`() {
    assertEquals(15L, PostNote.fee(1_000))
    assertEquals(16L, PostNote.fee(1_001))
  }

  @Test
  fun `a little gold still costs one`() {
    assertEquals(1L, PostNote.fee(10))
  }

  @Test
  fun `no gold costs nothing`() {
    assertEquals(0L, PostNote.fee(0))
  }
}
