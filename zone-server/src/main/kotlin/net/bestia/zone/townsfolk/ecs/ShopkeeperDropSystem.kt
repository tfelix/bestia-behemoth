package net.bestia.zone.townsfolk.ecs

import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.economy.shop.MerchantStock
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.spawn.ecs.DeathSystem
import net.bestia.zone.battle.ecs.damage.PlayerDeathSystem
import net.bestia.zone.townsfolk.conversation.SpeakerResolver
import org.springframework.stereotype.Component
import kotlin.random.Random

/**
 * A killed shopkeeper drops a little of the town's coin where they fell. It comes out of the town's treasury, so
 * nothing is made; a shopkeeper carries pocket change, never a payday.
 *
 * Before [DeathSystem], which removes the body and with it who it was.
 */
@Component
class ShopkeeperDropSystem(
  private val speakers: SpeakerResolver,
  private val stock: MerchantStock,
  private val economy: SettlementEconomyService,
  private val commodities: CommodityItems,
  private val spawner: LootItemEntitySpawner,
  private val config: EconomyConfig,
  private val random: Random = Random.Default,
) : System {
  override val phase = Phase.DEATH
  override val after = setOf(PlayerDeathSystem::class)
  override val before = setOf(DeathSystem::class)

  override val reads: ComponentClassSet = setOf(Dead::class, Townsfolk::class, Position::class)
  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    val coinItemId = commodities.coinItemId() ?: return

    world.query(Dead::class, Townsfolk::class).each { victim ->
      val identity = get<Townsfolk>().identity
      val keptShop = stock.forBusiness(speakers.of(victim, identity)?.business) != null
      val at = world.get(victim, Position::class)?.toVec3L()
      if (!keptShop || at == null) return@each

      val town = TownsfolkIdentity.settlementOf(identity)
      val treasury = economy.marketOf(town)?.treasuryWith(0) ?: return@each
      val coins = economy.payFor(town, (treasury * config.shopkeeperDropShare * random.nextDouble(0.5, 1.0)).toLong())

      if (coins > 0) spawner.spawnLootItem(world, coinItemId, coins.toInt(), at)
    }
  }
}
