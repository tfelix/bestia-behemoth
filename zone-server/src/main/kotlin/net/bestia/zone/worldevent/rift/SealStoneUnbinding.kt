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
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component

/** Unbind breaks the seal stone it is aimed at. The stone spills its mana, as an old seal does when it cracks. */
@Component
class SealStoneUnbinding(
  private val stones: SealStones,
  private val shattering: SealStoneShattering,
  private val provinces: ProvinceService,
  private val worldService: WorldService,
  private val events: ApplicationEventPublisher,
  private val out: OutMessageProcessor,
) : SealUnbinding {

  override fun unbind(world: World, caster: EntityId, at: Vec3L): Boolean {
    val stone = stones.all()
      .map { it to Vec3L(it.x, it.y, it.z) }
      .filter { (_, position) -> position.distance(at) <= AIM_VOXELS }
      .minByOrNull { (_, position) -> position.distance(at) }
    if (stone == null) {
      // The cast is paid by now, so at least the caster learns why nothing broke.
      world.get(caster, Account::class)?.let { out.sendToPlayer(it.accountId, OperationErrorSMSG(OpError.FACTION_NO_SEAL_STONE)) }
      return false
    }

    val (stored, position) = stone
    shattering.shatter(world, stored)
    val voxel = worldService.config.voxelSize
    val province = provinces.provinceAt(position.x * voxel, position.y * voxel)?.index ?: return true
    events.publishEvent(SealStoneBrokenEvent(province, caster, position))
    return true
  }

  private companion object {
    /** A click on the stone lands on the ground beside it. */
    const val AIM_VOXELS = 3L
  }
}
