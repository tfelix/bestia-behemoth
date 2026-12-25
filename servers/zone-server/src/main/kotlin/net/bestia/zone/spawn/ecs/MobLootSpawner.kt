package net.bestia.zone.spawn.ecs

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.bestia.loot.LootDrop
import net.bestia.zone.bestia.persistence.LootItemRepository
import net.bestia.zone.ecs.core.World
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.item.stat.ItemRoll
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.stat.ItemStatRoller
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import kotlin.random.Random

/**
 * Rolls a killed mob's drop table and puts what drops on the ground.
 *
 * Gear with random stats rolls them here, capped at the mob's level, so a stronger mob drops a better copy. The
 * roll lies on the ground with the item and becomes the copy whoever picks it up gets.
 */
@Component
class MobLootSpawner(
  private val lootItemRepository: LootItemRepository,
  private val lootItemEntitySpawner: LootItemEntitySpawner,
  private val itemStats: ItemStatCatalog,
  private val roller: ItemStatRoller,
  private val gameLog: GameLog = GameLog.SILENT,
) {

  // Read once: drops are imported at boot and never change, and every kill on the tick reads them.
  private val dropsBySpecies: Map<Long, List<LootDrop>> by lazy {
    lootItemRepository.findAllDrops().groupBy { it.bestiaId }
  }

  /** Loads the drop table now, at boot, so the first kill on the tick does not reach the database. */
  fun warmUp() {
    dropsBySpecies.size
  }

  /**
   * Every drop's chance is multiplied by [chanceFactor]. Without [loot], anybody may pick the drops up at once.
   * [mobLevel] caps what a dropped item with random stats may roll.
   */
  fun spawnLoot(
    world: World,
    bestiaId: Long,
    pos: Vec3L,
    loot: KillLootClaims.KillLoot?,
    chanceFactor: Double = 1.0,
    mobLevel: Int = 1,
  ): List<EntityId> {
    val lootItems = dropsBySpecies[bestiaId] ?: emptyList()

    val spawnItems = lootItems.filter { lootItem ->
      val roll = Random.nextInt(1, 1_0001) // 1 to 10000 inclusive

      roll <= lootItem.dropChance * chanceFactor
    }

    LOG.debug { "Spawning loot $spawnItems from bestia $bestiaId ($lootItems) on pos $pos" }

    loot?.leadMasterId?.let { masterId -> spawnItems.forEach { logIfRare(masterId, it, pos) } }

    return spawnItems.map { spawnItem ->
      lootItemEntitySpawner.spawnLootItem(
        world,
        itemId = spawnItem.itemId,
        amount = 1,
        pos = pos,
        lootClaims = loot?.claimsForNextDrop() ?: emptyList(),
        roll = rollFor(spawnItem.itemId, mobLevel),
        isKillLoot = true,
      )
    }
  }

  private fun logIfRare(masterId: Long, drop: LootDrop, pos: Vec3L) {
    if (drop.dropChance !in 1..RARE_CHANCE) return

    val oneIn = CHANCE_SCALE / drop.dropChance
    gameLog.record(GameEvent(GameEventKind.RARE_DROP, masterId, itemId = drop.itemId, amount = oneIn.toLong(), at = pos))
  }

  /** Null for an item without random stats, which is most drops: it is the plain copy anyway. */
  private fun rollFor(itemId: Long, mobLevel: Int): ItemRoll? {
    val sheet = itemStats.sheetOf(itemId)
    if (sheet.randomStats == null) return null

    return roller.roll(sheet, cap = mobLevel)
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** A `dropChance` of this always drops. */
    private const val CHANCE_SCALE = 10_000

    /** One in a hundred, or rarer, is worth a line in the log. */
    private const val RARE_CHANCE = 100
  }
}
