package net.bestia.zone.recap.ecs

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.recap.NotablePlaces
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/** Logs each province a master sets foot in and each ruin, grave and battlefield it comes to. */
@Component
class ExplorationSystem(
  private val worldService: WorldService,
  private val provinces: ProvinceService,
  private val places: NotablePlaces,
  private val gameLog: GameLog,
) : System {

  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(3f)
  override val reads: ComponentClassSet = setOf(Master::class, Position::class)
  override val writes: ComponentClassSet = emptySet()

  /** What this node already logged. A restart logs a place a master stands in again, which changes no first. */
  private val seen = HashSet<Seen>()

  private data class Seen(val masterId: Long, val kind: GameEventKind, val index: Int)

  override fun update(world: World, deltaTime: Float) {
    val voxelSize = worldService.config.voxelSize
    world.query(Master::class, Position::class).each { _ ->
      val masterId = get<Master>().masterId
      val at = get<Position>().toVec3L()
      val east = at.x * voxelSize
      val north = at.y * voxelSize

      val province = provinces.provinceAt(east, north)
      if (province != null && seen.add(Seen(masterId, GameEventKind.PROVINCE_ENTERED, province.index))) {
        gameLog.record(
          GameEvent(
            GameEventKind.PROVINCE_ENTERED, masterId, subject = "${province.index}", detail = province.name, at = at,
          )
        )
      }
      for (place in places.at(east, north)) {
        if (!seen.add(Seen(masterId, GameEventKind.PLACE_FOUND, place.site))) continue
        gameLog.record(
          GameEvent(
            GameEventKind.PLACE_FOUND, masterId, subject = "${place.site}", cause = place.kind.name,
            detail = place.name, at = at,
          )
        )
      }
    }
  }

  @EventListener
  fun onWorldRecreated(event: WorldRecreatedEvent) {
    seen.clear()
  }
}
