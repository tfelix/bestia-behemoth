package net.bestia.zone.crafting

import net.bestia.zone.crafting.CraftingFixture.Companion.COIN_ITEM_ID
import net.bestia.zone.crafting.CraftingFixture.Companion.INPUT_ITEM
import net.bestia.zone.crafting.CraftingFixture.Companion.SKILL_ID
import net.bestia.zone.crafting.CraftingFixture.Companion.recipe
import net.bestia.zone.crafting.CraftingFixture.Companion.stack
import net.bestia.zone.battle.ecs.skill.Crafting
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.economy.CoinReserve
import net.bestia.zone.entity.GameMetrics.CoinSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

/**
 * A mint strikes the gold of the bar itself: the Minting level decides how much of it becomes coin, and the waste goes
 * to the world reserve. Nothing about it waits on the reserve.
 */
class MintTest {

  private val mint = recipe(
    id = 1,
    identifier = "GOLD_COIN",
    output = Recipe.ItemStack(itemId = COIN_ITEM_ID, amount = BAR_GOLD),
    inputs = listOf(Recipe.ItemStack(itemId = INPUT_ITEM, amount = 1)),
  )

  @Test
  fun `a novice minter recovers sixty percent and the reserve takes the waste`() {
    val purse = CountingReserve()
    val fixture = CraftingFixture(listOf(mint), reserve = purse)
    val crafter = minter(fixture, mintingLevel = 1)

    fixture.service.resolve(fixture.world, crafter, Crafting(recipeId = mint.id, targetUniqueId = 0, totalSeconds = 1f))

    assertEquals(6_000, fixture.world.get(crafter, ObtainItemIntent.CreateItemIntent::class)!!.amount)
    assertEquals(listOf(BAR_GOLD.toDouble() to 6_000.0), purse.mints)
  }

  @Test
  fun `a master minter recovers the whole bar`() {
    val purse = CountingReserve()
    val fixture = CraftingFixture(listOf(mint), reserve = purse)
    val crafter = minter(fixture, mintingLevel = 5)

    fixture.service.resolve(fixture.world, crafter, Crafting(recipeId = mint.id, targetUniqueId = 0, totalSeconds = 1f))

    assertEquals(BAR_GOLD, fixture.world.get(crafter, ObtainItemIntent.CreateItemIntent::class)!!.amount)
    assertEquals(listOf(BAR_GOLD.toDouble() to BAR_GOLD.toDouble()), purse.mints)
  }

  @Test
  fun `an empty reserve does not stop a mint`() {
    val purse = CountingReserve(balance = 0.0)
    val fixture = CraftingFixture(listOf(mint), reserve = purse)
    val crafter = minter(fixture, mintingLevel = 1)

    fixture.service.resolve(fixture.world, crafter, Crafting(recipeId = mint.id, targetUniqueId = 0, totalSeconds = 1f))

    assertNotNull(fixture.world.get(crafter, ObtainItemIntent.CreateItemIntent::class), "the mint waited on the reserve")
  }

  @Test
  fun `an ordinary craft never touches the reserve`() {
    val forge = recipe(id = 2, identifier = "PRODUCE_ONE")
    val purse = CountingReserve()
    val fixture = CraftingFixture(listOf(forge), reserve = purse)
    val crafter = minter(fixture, mintingLevel = 1)

    fixture.service.resolve(fixture.world, crafter, Crafting(recipeId = forge.id, targetUniqueId = 0, totalSeconds = 1f))

    assertNotNull(fixture.world.get(crafter, ObtainItemIntent.CreateItemIntent::class))
    assertEquals(emptyList<Pair<Double, Double>>(), purse.mints)
    assertEquals(0.0, purse.charged)
  }

  private fun minter(fixture: CraftingFixture, mintingLevel: Int): Long {
    return fixture.givenCrafter(items = listOf(stack(INPUT_ITEM, INPUTS_HELD)), knownSkills = mapOf(SKILL_ID to mintingLevel))
  }

  private class CountingReserve(private val balance: Double = 1e9) : CoinReserve {
    var charged: Double = 0.0
    val mints = mutableListOf<Pair<Double, Double>>()

    override fun available(): Double {
      return balance
    }

    override fun charge(coins: Double, source: CoinSource) {
      charged += coins
    }

    override fun mint(goldValue: Double, struck: Double) {
      mints += goldValue to struck
    }
  }

  private companion object {
    const val BAR_GOLD = 10_000

    /** Enough for the ordinary recipe too, which takes more than a mint's single bar. */
    const val INPUTS_HELD = 4
  }
}
