package net.bestia.zone.faction.temple

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.kit.StructureKitScript
import net.bestia.zone.util.EntityId

/** A Cornerstone a member puts down, and its Order raises a temple, or its [citadel], there. */
abstract class CornerstoneKit(
  structures: PlayerStructureService,
  buildHours: Double,
  private val placement: TemplePlacement,
  private val sites: TempleSites,
  private val out: OutMessageProcessor,
  private val citadel: Boolean,
) : StructureKitScript(structures, StaticEntityKind.TEMPLE_SITE, (buildHours * SECONDS_PER_HOUR).toFloat()) {

  override fun mayBuildAt(world: World, userId: EntityId, at: Vec3L): Boolean {
    val refusal = placement.refusal(world, userId, at, citadel) ?: return true

    world.get(userId, Account::class)?.accountId?.let { out.sendToPlayer(it, OperationErrorSMSG(refusal)) }
    return false
  }

  override fun onConstructionBegun(world: World, userId: EntityId, siteId: EntityId) {
    sites.found(world, userId, siteId, citadel)
  }

  private companion object {
    const val SECONDS_PER_HOUR = 3600.0
  }
}
