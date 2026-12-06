package net.bestia.zone.skill

import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.GuildMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals

/** Who a guild skill cast around a point reaches. */
class GuildMatesTest {

  private val world = testWorld()

  @Test
  fun `the members and their bestias within the radius, and no one else`() {
    val caster = master(masterId = 1, accountId = 10, guildId = GUILD, at = Vec3L(0, 0, 0))
    val near = master(masterId = 2, accountId = 20, guildId = GUILD, at = Vec3L(3, 4, 0))
    master(masterId = 3, accountId = 30, guildId = GUILD, at = Vec3L(6, 0, 0))
    master(masterId = 4, accountId = 40, guildId = OTHER_GUILD, at = Vec3L(1, 0, 0))
    val nearBestia = bestia(ownerMasterId = 2, accountId = 20, at = Vec3L(0, 5, 0))
    bestia(ownerMasterId = 4, accountId = 40, at = Vec3L(0, 1, 0))

    val reached = GuildMates.near(world, GUILD, Vec3L(0, 0, 0), radiusMetres = 5).toSet()

    assertEquals(setOf(caster, near, nearBestia), reached)
  }

  @Test
  fun `height does not count`() {
    val above = master(masterId = 1, accountId = 10, guildId = GUILD, at = Vec3L(0, 0, 40))

    assertEquals(listOf(above), GuildMates.near(world, GUILD, Vec3L(0, 0, 0), radiusMetres = 5))
  }

  private fun master(masterId: Long, accountId: Long, guildId: Long, at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, Master(masterId))
      add(id, Account(accountId))
      add(id, GuildMembership(guildId, taxPercent = 5))
      add(id, Position.fromVec3(at))
    }
  }

  private fun bestia(ownerMasterId: Long, accountId: Long, at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, OwnedBestia(masterId = ownerMasterId, playerBestiaId = id))
      add(id, Account(accountId))
      add(id, Position.fromVec3(at))
    }
  }

  private companion object {
    const val GUILD = 1L
    const val OTHER_GUILD = 2L
  }
}
