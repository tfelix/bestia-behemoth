package net.bestia.zone.crafting.station

import io.mockk.mockk
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.station.QueueEntry
import net.bestia.zone.prop.station.WorkAssignment
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** A playing master at the origin, and as many stations of theirs as a test puts up, in the real registry. */
class OwnedStationsFixture {

  val now: Instant = Instant.parse("2026-12-25T12:00:00Z")
  val world: EcsWorld = testWorld()
  val structures = PlayerStructureRegistry(mockk(relaxed = true), mockk(relaxed = true), mockk())
  val connections = ConnectionInfoService()
  val workers = StationWorkers(structures, connections)
  val work = StationWork()
  val pauses = StationPauses(work, workers)
  val workplaces = MasterWorkplaces(structures, workers, work, mockk(relaxed = true), Clock.fixed(now, ZoneOffset.UTC))

  val master: EntityId = world.createEntity { id ->
    add(id, Master(masterId = OWNER, name = "Joiner"))
    add(id, Account(ACCOUNT))
    add(id, Position.fromVec3(Vec3L(0, 0, 0)))
  }

  init {
    connections.activateSession(ACCOUNT, masterId = OWNER, masterEntityId = master)
  }

  /** A station [tilesAway] from the origin with one entry in its queue, or as the test left it since. */
  fun givenStation(tilesAway: Long, kind: StaticEntityKind = StaticEntityKind.WORKBENCH): StructureEntry {
    val station = structures.place(kind, OWNER, ACCOUNT, Vec3L(tilesAway, 0, 0), yaw = 0f, chunkX = 0, chunkY = 0)
    fillQueue(station.id)

    return now(station.id)
  }

  fun fillQueue(structureId: Long) {
    structures.setStationContents(structureId, listOf(QueueEntry(recipeId = 1, amount = 1)), emptyMap())
  }

  fun emptyQueue(structureId: Long) {
    structures.setStationContents(structureId, emptyList(), emptyMap())
  }

  fun now(structureId: Long): StructureEntry {
    return checkNotNull(structures.of(structureId))
  }

  fun givenBestia(): EntityId {
    return world.createEntity { id ->
      add(id, OwnedBestia(masterId = OWNER, playerBestiaId = PLAYER_BESTIA))
      add(id, Position.fromVec3(Vec3L(0, 0, 0)))
    }
  }

  fun moveMasterTo(tiles: Long) {
    world.add(master, Position.fromVec3(Vec3L(tiles, 0, 0)))
  }

  fun workplaceOf(entityId: EntityId): Long? {
    return world.get(entityId, WorkAssignment::class)?.structureId
  }

  companion object {
    const val OWNER = 42L
    const val ACCOUNT = 4L
    const val PLAYER_BESTIA = 13L
  }
}
