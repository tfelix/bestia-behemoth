package net.bestia.zone.spawn.ecs

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component as SpringComponent

/**
 * A killed player bestia drops its bag as kill loot, the way a mob drops its drop table. Worn gear stays on the
 * body. Under a Keepsake Ward the bag drops as one warded bundle instead, see [FallenBagSave]. The database
 * gives the items up first, so a drop never copies one.
 */
@SpringComponent
class BestiaBagDropSystem(
  private val bagSave: FallenBagSave,
  private val lootItemEntitySpawner: LootItemEntitySpawner,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val worldView: WorldView,
  private val deletedRows: PersistedEntityDeletionQueue,
) : System {
  override val phase = Phase.DEATH
  override val after = setOf(DeathSystem::class)

  override val reads: ComponentClassSet = setOf(OwnedBestia::class, Position::class, TakenDamage::class, Account::class)
  override val writes: ComponentClassSet = setOf(Dead::class, StatusEffects::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(Dead::class, OwnedBestia::class).each { id ->
      val dead = get<Dead>()
      if (dead.bagDropped) {
        return@each
      }
      dead.bagDropped = true

      val owner = get<OwnedBestia>()
      // Taken now: a respawn moves the body and clears its damage before the job may run.
      val fellAt = world.get(id, Position::class)?.toVec3L() ?: return@each
      val killer = world.get(id, TakenDamage::class)?.topAccount(world)
      val warded = world.get(id, StatusEffects::class)?.removeEffect(StatusEffectId.KEEPSAKE_WARD.id) == true

      // Keyed by the master like every other write to its containers, so a loot grant still queued lands first.
      asyncJobExecutor.submit(owner.masterId) { dropBag(id, owner, fellAt, killer, warded) }
    }
  }

  private fun dropBag(bestiaEntityId: EntityId, owner: OwnedBestia, fellAt: Vec3L, killer: Long?, warded: Boolean) {
    val dropped = bagSave.save(owner, fellAt, warded)
    if (dropped.removed.isEmpty()) {
      return
    }

    // A bestia lost for good has left the world already: no live bag is left to mirror, the database's word stands.
    val wasHeld = worldView.modify(bestiaEntityId) { id ->
      get(id, Inventory::class)?.let { inventory -> dropped.removed.map { inventory.mirror(it) } }
        ?: dropped.removed.map { false }
    } ?: dropped.removed.map { true }

    val bundle = dropped.bundle
    if (bundle != null) {
      worldView.read { lootItemEntitySpawner.spawnSaved(this, bundle) }
      return
    }

    val (lying, unheld) = dropped.piles.zip(wasHeld).partition { (_, held) -> held }
    if (unheld.isNotEmpty()) {
      LOG.warn {
        "${unheld.size} items left bestia ${owner.playerBestiaId} in DB but not its live bag; they are not dropped"
      }
      unheld.forEach { (pile, _) -> deletedRows.enqueue(pile.entityId) }
    }

    worldView.read {
      lying.forEach { (pile, _) -> lootItemEntitySpawner.spawnSaved(this, pile, lootOwner = killer) }
    }
  }

  private fun Inventory.mirror(item: ItemContainer.DetachedItem): Boolean {
    return mirrorRemoval(item.template.id, item.amount, item.instance?.id ?: 0L) != null
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
