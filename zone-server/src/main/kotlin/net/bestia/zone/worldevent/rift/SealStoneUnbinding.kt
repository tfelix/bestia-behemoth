package net.bestia.zone.worldevent.rift

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.casting.SealUnbinding
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.worldevent.ward.WardTakedown
import net.bestia.zone.worldevent.ward.Wards
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component

/**
 * Unbind breaks the seal stone or ward pillar it is aimed at. Either spills its mana, as an old seal does when it
 * cracks. Both hold only mana taken from the land, so breaking one is a deed nobody can farm.
 */
@Component
class SealStoneUnbinding(
  private val stones: SealStones,
  private val shattering: SealStoneShattering,
  private val wards: Wards,
  private val wardTakedown: WardTakedown,
  private val provinces: ProvinceService,
  private val worldService: WorldService,
  private val events: ApplicationEventPublisher,
  private val out: OutMessageProcessor,
) : SealUnbinding {

  override fun unbind(world: World, caster: EntityId, at: Vec3L): Boolean {
    val broken = breakStone(world, at) ?: breakWard(world, at)
    if (broken == null) {
      // The cast is paid by now, so at least the caster learns why nothing broke.
      world.get(caster, Account::class)?.let { out.sendToPlayer(it.accountId, OperationErrorSMSG(OpError.FACTION_NO_SEAL_STONE)) }
      return false
    }

    val voxel = worldService.config.voxelSize
    val province = provinces.provinceAt(broken.x * voxel, broken.y * voxel)?.index ?: return true
    events.publishEvent(SealStoneBrokenEvent(province, caster, broken))
    return true
  }

  /** @return where the broken stone stood, or null when none stands near [at] */
  private fun breakStone(world: World, at: Vec3L): Vec3L? {
    val (stone, position) = stones.all()
      .map { it to Vec3L(it.x, it.y, it.z) }
      .filter { (_, position) -> position.distance(at) <= AIM_VOXELS }
      .minByOrNull { (_, position) -> position.distance(at) }
      ?: return null

    shattering.shatter(world, stone)
    return position
  }

  private fun breakWard(world: World, at: Vec3L): Vec3L? {
    val (ward, position) = wards.all()
      .map { it to Vec3L(it.x, it.y, it.z) }
      .filter { (_, position) -> position.distance(at) <= AIM_VOXELS }
      .minByOrNull { (_, position) -> position.distance(at) }
      ?: return null

    wardTakedown.takeDown(world, ward)
    return position
  }

  private companion object {
    /** A click on the stone lands on the ground beside it. */
    const val AIM_VOXELS = 3L
  }
}
