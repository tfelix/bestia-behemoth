package net.bestia.zone.crafting.repair

import net.bestia.zone.ai.domain.bestia.OpenRepair
import net.bestia.zone.ai.domain.bestia.StructureRepairs
import net.bestia.zone.ai.domain.bestia.WorkArea
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.crafting.repair.ecs.Repairing
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/** Repairs as a builder bestia does them: the same as a master's, from its own bag. */
@Service
class BestiaRepairs(
  private val repairs: RepairService,
  private val structures: PlayerStructureRegistry,
) : StructureRepairs {

  override val reads: ComponentClassSet = setOf(OwnedBestia::class, PlayerStructureIdentity::class, Repairing::class)
  override val writes: ComponentClassSet = setOf(Repairing::class, Inventory::class, Health::class)

  override fun damagedIn(world: World, bestiaId: EntityId, area: WorkArea): List<OpenRepair> {
    val masterId = world.get(bestiaId, OwnedBestia::class)?.masterId ?: return emptyList()
    val mine = structures.all().filter { it.ownerMasterId == masterId && !it.isUnderConstruction && area.contains(it.position) }
    if (mine.isEmpty()) return emptyList()

    // Only a building in the world can be repaired, so a whole one far off is never even looked up.
    val entityOf = HashMap<Long, EntityId>()
    world.each(PlayerStructureIdentity::class) { id, identity -> entityOf[identity.structureId] = id }

    return mine.mapNotNull { entry ->
      val targetId = entityOf[entry.id] ?: return@mapNotNull null
      val target = repairs.targetOf(world, targetId) ?: return@mapNotNull null
      val needsRepair = repairs.missingHpOf(world, targetId, target) > 0 && repairs.mayRepairHere(world, bestiaId, target)

      if (needsRepair) OpenRepair(entry.id, targetId, entry.position) else null
    }
  }

  override fun start(world: World, bestiaId: EntityId, repair: OpenRepair): Boolean {
    if (isRepairing(world, bestiaId, repair)) return true

    return repairs.toggle(world, bestiaId, repair.targetEntityId) == null
  }

  override fun isRepairing(world: World, bestiaId: EntityId, repair: OpenRepair): Boolean {
    return world.get(bestiaId, Repairing::class)?.targetEntityId == repair.targetEntityId
  }
}
