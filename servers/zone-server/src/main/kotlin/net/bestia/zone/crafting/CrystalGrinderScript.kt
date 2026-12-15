package net.bestia.zone.crafting

import net.bestia.zone.casting.ReagentPayment
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.ItemOwner
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.skill.persistence.SkillReagent
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Grinds one Mana Crystal from the user's bag into Mana Dust. The grinder is used up with it.
 *
 * A tool item rather than a station recipe, so nobody stands in line at a station for a one-step job. Without a
 * crystal in the bag nothing happens and the grinder is kept.
 */
@Component
class CrystalGrinderScript(
  private val items: ItemTemplateRegistry,
  private val reagents: ReagentPayment,
) : ItemScript {

  override val itemId: Long = ITEM_ID

  override fun execute(world: World, userId: EntityId, args: ScriptArgs): Boolean {
    // ReagentPayment lets a creature without an owner pay nothing; a grinder needs a real bag to take from.
    ItemOwner.of(world, userId) ?: return false
    val crystal = items.idOf(MANA_CRYSTAL) ?: return false
    val dust = items.idOf(MANA_DUST) ?: return false

    if (!reagents.pay(world, userId, listOf(SkillReagent(MANA_CRYSTAL, 1, crystal)))) return false

    // Added to whatever the entity is already due this tick, because a second intent would replace the first.
    val due = world.get(userId, CreateItemsIntent::class)?.grants.orEmpty()
    world.add(userId, CreateItemsIntent(due + CreateItemIntent(dust, DUST_PER_CRYSTAL)))

    return true
  }

  companion object {
    /** `crystal_grinder` in items.yml. */
    const val ITEM_ID = 808L

    const val DUST_PER_CRYSTAL = 3

    private const val MANA_CRYSTAL = "mana_crystal"
    private const val MANA_DUST = "mana_dust"
  }
}
