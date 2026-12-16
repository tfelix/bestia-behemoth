package net.bestia.zone.cluster.ghost

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class GhostDuesTest {

  private val world = testWorld()
  private val onTheWire = mutableListOf<Pair<Int, ByteArray>>()
  private val link = mockk<NodeLink> {
    every { send(any(), LinkTopic.GHOST_OWED, any()) } answers {
      onTheWire += firstArg<Int>() to thirdArg<ByteArray>()
      true
    }
  }

  /** Owes one fixed payload for [owedBy] and records what it is given. */
  private inner class Letters(override val kind: Int = 7) : OwedToOwner {
    val given = mutableListOf<Pair<EntityId, ByteArray>>()

    override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
      owedBy.forEach { owed(it, OWNER, LETTER) }
    }

    override fun give(world: World, entityId: EntityId, payload: ByteArray) {
      given += entityId to payload
    }
  }

  private val owedBy = mutableListOf<EntityId>()
  private val letters = Letters()
  private val sut = GhostDues(listOf(letters), link)

  @Test
  fun `what is owed goes to the owner and is given to the entity there`() {
    val entity = world.createEntity { }
    owedBy += entity

    sut.carry(world)
    sut.arrived(world, onTheWire.single().second)

    assertEquals(OWNER, onTheWire.single().first)
    assertEquals(entity, letters.given.single().first)
    assertContentEquals(LETTER, letters.given.single().second)
  }

  @Test
  fun `nothing is given to an entity that is gone, or that is only a copy here`() {
    val gone = world.createEntity { }
    val copy = world.createEntity { id -> add(id, Ghost(OWNER)) }
    owedBy += listOf(gone, copy)
    sut.carry(world)
    world.destroy(gone)

    onTheWire.forEach { sut.arrived(world, it.second) }

    assertEquals(emptyList(), letters.given)
  }

  @Test
  fun `two kinds with one wire id are refused`() {
    assertThrows<IllegalArgumentException> { GhostDues(listOf(Letters(7), Letters(7)), link) }
  }

  private companion object {
    const val OWNER = 32
    val LETTER = byteArrayOf(1, 2, 3)
  }
}
