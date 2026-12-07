package net.bestia.zone.questgen.heir

import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.ThreadKind
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.GuildMembership
import net.bestia.zone.questgen.plan.QuestLandmarks
import net.bestia.zone.respawn.HouseRespawnPoints
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkCoords
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import kotlin.math.cos
import kotlin.math.sin

/**
 * The founders' tombs of the old houses that lost their heir, which a guild may claim. The heirs' chest stands
 * beside the founder's headstone, and the heirs get up in front of it when they fall.
 */
@Component
class HouseTombs(
  private val worldService: WorldService,
  private val landmarks: QuestLandmarks,
) : HouseRespawnPoints {

  /**
   * @param last the ruler the house ended with, who names the house's quest
   * @param settlement the town whose cemetery holds the tomb
   */
  class Tomb(val dynasty: Int, val last: Int, val settlement: Int, val chest: Vec3L, val chestYaw: Float, val rest: Vec3L)

  @Volatile
  private var tombs: Map<Int, Tomb>? = null

  fun all(): Collection<Tomb> {
    return byDynasty().values
  }

  fun of(dynasty: Int): Tomb? {
    return byDynasty()[dynasty]
  }

  fun atChest(position: Vec3L): Tomb? {
    return all().firstOrNull { it.chest.x == position.x && it.chest.y == position.y }
  }

  override fun respawnPointFor(world: World, masterEntityId: EntityId): Vec3L? {
    val dynasty = world.get(masterEntityId, GuildMembership::class)?.houseDynasty ?: return null

    return of(dynasty)?.rest
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    tombs = null
  }

  private fun byDynasty(): Map<Int, Tomb> {
    tombs?.let { return it }

    val chronicle = worldService.generated.world.chronicle
    val found = chronicle.threads
      .filter { it.kind == ThreadKind.HOUSE_WITHOUT_HEIR }
      .mapNotNull { thread ->
        val last = thread.actors.first().takeIf { it.type == ActorType.FIGURE }?.index ?: return@mapNotNull null
        val dynasty = chronicle.figures.getOrNull(last)?.dynasty ?: return@mapNotNull null
        val founder = chronicle.dynasties.getOrNull(dynasty)?.founder ?: return@mapNotNull null
        val headstone = landmarks.graveOf(founder) ?: return@mapNotNull null
        tombOf(dynasty, last, headstone)
      }
      .associateBy { it.dynasty }

    return found.also { tombs = it }
  }

  /** The headstone faces away from the tomb: the chest stands beside it, the heirs get up in front of it. */
  private fun tombOf(dynasty: Int, last: Int, headstone: QuestLandmarks.Spot): Tomb {
    val facing = Vec2d(cos(headstone.facing), sin(headstone.facing))
    val beside = Vec2d(-facing.y, facing.x)

    return Tomb(
      dynasty = dynasty,
      last = last,
      settlement = headstone.settlement,
      chest = standingAt(headstone.at + beside * CHEST_GAP_METRES),
      // The model's front faces +x before turning, as `TempleFurnishings.directionYaw` has it.
      chestYaw = (-headstone.facing).toFloat(),
      rest = standingAt(headstone.at + facing * REST_GAP_METRES),
    )
  }

  private fun standingAt(point: Vec2d): Vec3L {
    val config = worldService.config
    val ground = worldService.generated.base.heightAt(point.x, point.y)

    return Vec3L(Math.round(point.x / config.voxelSize), Math.round(point.y / config.voxelSize), ChunkCoords.standingZ(config, ground))
  }

  private companion object {
    const val CHEST_GAP_METRES = 1.8
    const val REST_GAP_METRES = 2.5
  }
}
