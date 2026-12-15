package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.persistence.TempleBindingRepository
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TempleBindingsTest {

  private val world = testWorld()
  private val jobs = mockk<AsyncJobExecutor> { every { submit(any<Any>(), any()) } answers { secondArg<() -> Unit>().invoke() } }
  private val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
  private val repository = mockk<TempleBindingRepository>(relaxed = true) { every { save(any()) } answers { firstArg() } }
  private val bindings = TempleBindings(repository, temples, jobs)

  private val temple = Temple(40L, Faction.CIRCLE, 4, Vec3L(100, 200, 30), 5L, Instant.EPOCH, Instant.EPOCH, standing = true)
  private val member = world.createEntity { id ->
    add(id, Master(masterId = 9L, name = "Ash"))
    add(id, FactionMembership(Faction.CIRCLE))
  }

  init {
    temples.put(temple)
    bindings.bind(9L, 40L)
  }

  @Test
  fun `a bound member gets up before the priest of its temple`() {
    assertEquals(Vec3L(108, 198, 30), bindings.respawnPointFor(world, member))
  }

  @Test
  fun `a member who left the Order gets up at its save point again`() {
    world.add(member, FactionMembership())

    assertNull(bindings.respawnPointFor(world, member))
  }

  @Test
  fun `a razed temple takes nobody back`() {
    bindings.release(40L)

    assertNull(bindings.respawnPointFor(world, member))
    verify { repository.deleteBySiteStructureId(40L) }
  }
}
