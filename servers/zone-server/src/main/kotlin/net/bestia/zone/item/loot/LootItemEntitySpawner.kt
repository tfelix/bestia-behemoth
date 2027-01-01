package net.bestia.zone.item.loot

import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.stat.ItemRoll
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.util.EntityId
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.item.ecs.GroundItemDecay
import net.bestia.zone.item.ecs.ItemEnchantments
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScripts
import net.bestia.zone.item.ecs.GroundItemIntegrity
import net.bestia.zone.item.ecs.GroundItemStack
import net.bestia.zone.item.ecs.LootClaim
import net.bestia.zone.item.ecs.LootProtection
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.item.persistence.LootSnapshot
import net.bestia.zone.persistence.FirstSaves
import net.bestia.zone.persistence.Persistent
import net.bestia.zone.geometry.Vec3L
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

/**
 * Spawns an item entity in the world which can be used to pickup.
 */
@Component
class LootItemEntitySpawner(
  private val zoneConfig: WorldRulesConfig,
  private val enchantmentScripts: ItemEnchantmentScripts,
  private val itemStats: ItemStatCatalog,
  private val clock: Clock = Clock.systemUTC(),
  private val firstSaves: FirstSaves = FirstSaves(),
) {

  /**
   * Spawns a single ground item entity at the given position which can be picked up. A rehydrated item passes
   * the [despawnAt] and [integrityLost] it was persisted with; a fresh drop gets the full time and is unharmed.
   * A [lootOwner] alone may pick it up for [lootProtectionSeconds]. Kill loot passes its [lootClaims] instead.
   *
   * The [enchantments] are the instance's own rows. A rehydrated item passes [enchantedSince] too, and its
   * enchantments are not told again that they were dropped. A drop that already has a row passes the [entityId] of
   * that row and [isRehydrated] false.
   */
  fun spawnLootItem(
    world: World,
    itemId: Long,
    amount: Int,
    pos: Vec3L,
    uniqueId: Long = 0,
    entityId: EntityId? = null,
    despawnAt: Instant? = null,
    integrityLost: Int = 0,
    lootOwner: Long? = null,
    /** Null for the world's usual head start. */
    lootProtectionSeconds: Float? = null,
    lootClaims: List<LootClaim> = emptyList(),
    provenance: ItemProvenance? = null,
    roll: ItemRoll? = null,
    /** Of a copy that has its own. Null: what its roll or its item says. */
    itemLevel: Int? = null,
    enchantments: List<ActiveItemEnchantment> = emptyList(),
    enchantedSince: Instant? = null,
    heldWeight: Int? = null,
    /** What a wild creature left behind goes away sooner than what a player put down. */
    isKillLoot: Boolean = false,
    isRehydrated: Boolean = entityId != null,
  ): EntityId {
    val configure: World.(EntityId) -> Unit = { id ->
      add(id, Position.fromVec3(pos))
      add(id, EntityVisual(VisualKind.ITEM, itemId, itemLevel ?: roll?.itemLevel ?: itemStats.itemLevelOf(itemId)))
      add(
        id,
        GroundItemStack(
          itemId = itemId,
          amount = amount,
          uniqueId = uniqueId,
          provenance = provenance,
          roll = roll,
          heldWeight = heldWeight,
        )
      )
      add(id, GroundItemIntegrity(lost = integrityLost))
      val claims = lootClaims.ifEmpty {
        listOfNotNull(lootOwner?.let { LootClaim(setOf(it), lootProtectionSeconds ?: zoneConfig.lootProtectionSeconds) })
      }
      if (claims.isNotEmpty()) {
        add(id, LootProtection(claims))
      }
      add(id, Persistent)
      if (enchantments.isNotEmpty()) {
        add(id, ItemEnchantments(enchantments, enchantedSince ?: clock.instant()))
      }
      // A unique item is one of a kind, and its instance would be lost with it, so only plain items decay.
      if (uniqueId == 0L) {
        val lifetime = if (isKillLoot) zoneConfig.killLootDespawnAfter else zoneConfig.groundItemDespawnAfter
        add(id, GroundItemDecay(despawnAt ?: clock.instant().plus(lifetime)))
      }
    }

    val spawned = if (entityId != null) world.createEntity(entityId, configure) else world.createEntity(configure)
    if (!isRehydrated) {
      enchantments.forEach { enchantmentScripts.of(it.enchantment).onDropped(world, spawned, it) }
    }

    if (entityId == null) firstSaves.expect(spawned)

    return spawned
  }

  /** Spawns a drop whose row [saved] was just written, so it lies there under the id of that row. */
  fun spawnSaved(world: World, saved: LootSnapshot, lootOwner: Long? = null): EntityId {
    return spawnLootItem(
      world,
      itemId = saved.itemId,
      amount = saved.amount,
      pos = Vec3L(saved.x, saved.y, saved.z),
      uniqueId = saved.uniqueId,
      entityId = saved.entityId,
      lootOwner = lootOwner,
      provenance = saved.provenance,
      roll = saved.roll,
      itemLevel = saved.itemLevel,
      enchantments = saved.enchantments,
      heldWeight = saved.heldWeight,
      isRehydrated = false,
    )
  }
}
