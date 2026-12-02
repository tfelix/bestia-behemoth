package net.bestia.zone.artificer.altar

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.artificer.persistence.BindingJob
import net.bestia.zone.artificer.persistence.BindingJobRepository
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.crafting.CraftBonusService
import net.bestia.zone.crafting.Crafters
import net.bestia.zone.crafting.Recipe
import net.bestia.zone.crafting.RecipeRegistry
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.enchant.AltarEnchantment
import net.bestia.zone.item.persistence.ItemInstanceRepository
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.postal.LetterService
import net.bestia.zone.postal.parcel.ParcelService
import net.bestia.zone.util.EntityId
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import kotlin.random.Random

/**
 * Magic Artisan bindings at an Enchantment Altar. The item and the ingredients leave the bag when it starts; the
 * item lies on the Altar, in the job's own container, for the craft duration of its level and runs on its own, like an
 * etching. Whatever the roll, the item comes back by post unless the failure destroyed it.
 *
 * An Altar binds one item at a time. Only an item from the Magic Artisan's own bag: a binding is not a service traded
 * at the Altar, it is traded like any finished item.
 */
@Service
class BindingJobs(
  private val recipes: RecipeRegistry,
  private val crafters: Crafters,
  private val bonuses: CraftBonusService,
  private val templates: ItemTemplateRegistry,
  private val worldView: WorldView,
  private val jobs: BindingJobRepository,
  private val inventoryService: InventoryService,
  private val itemInstances: ItemInstanceRepository,
  private val parcels: ParcelService,
  private val letters: LetterService,
  private val asyncJobs: AsyncJobExecutor,
  private val transactions: TransactionTemplate,
  private val out: OutMessageProcessor,
  private val clock: Clock = Clock.systemUTC(),
  private val random: Random = Random.Default,
) {

  /** What the tick knows of the Magic Artisan when a binding starts; the roll is settled from it. */
  private class Artisan(val accountId: Long, val masterId: Long, val name: String, val entityId: EntityId)

  /** What leaves the bag when a binding starts, to give back should the database refuse it. */
  private class Taken(val item: Inventory.Item, val inputs: List<Inventory.Item>)

  /**
   * The master at [artisanId] binds [recipeId]'s enchantment into the item [uniqueId] from their bag, at the Altar
   * [structureId]. The item and the ingredients leave the bag now; the rest is checked off the tick, and a refusal
   * gives them back.
   */
  fun start(world: World, artisanId: EntityId, structureId: Long, recipeId: Long, uniqueId: Long): OpError? {
    val recipe = recipes.of(recipeId)?.takeIf { it.binds } ?: return OpError.CRAFT_NOT_POSSIBLE
    val binding = checkNotNull(recipe.binding)
    val crafter = crafters.of(world, artisanId, artisanId) ?: return OpError.CRAFT_NOT_POSSIBLE
    val known = crafter.skills
    if (known?.knowsSkill(recipe.requiredSkillId, recipe.requiredSkillLevel) != true || !crafter.knowsBlueprint(recipe)) {
      return OpError.CRAFT_NOT_POSSIBLE
    }

    val accountId = world.get(artisanId, Account::class)?.accountId ?: return OpError.CRAFT_NOT_POSSIBLE
    val inventory = world.get(artisanId, Inventory::class) ?: return OpError.CRAFT_NOT_POSSIBLE
    val item = inventory.getItems().firstOrNull { uniqueId != 0L && it.uniqueId == uniqueId && !it.equipped }
      ?: return OpError.EQUIP_ITEM_NOT_FOUND
    refusalFor(binding, item)?.let { return it }

    val taken = take(inventory, item, recipe) ?: return OpError.CRAFT_MISSING_MATERIALS
    val attributes = world.get(artisanId, CombatStats::class)?.values?.attributes
    val chance = bonuses.successChance(known, recipe, attributes)
    val seconds = bonuses.craftSeconds(known, recipe, item.itemLevel.coerceAtLeast(1))
    val destroyChance = bonuses.bindingDestroyChance(known)
    val artisan = Artisan(accountId, crafter.master.masterId, crafter.master.name, artisanId)

    asyncJobs.submit(artisan.masterId) {
      val refusal = begin(artisan, structureId, recipe, item, chance, destroyChance, seconds)
      if (refusal != null) {
        worldView.modify(artisanId) { id ->
          get(id, Inventory::class)?.let { bag -> (taken.inputs + taken.item).forEach(bag::addItem) }
        }
        out.sendToPlayer(artisan.accountId, OperationErrorSMSG(refusal))
      }
    }

    return null
  }

  /** The enchantment has to fit the kind of item, and the item has to reach the crystal tier's level. */
  private fun refusalFor(binding: Recipe.Binding, item: Inventory.Item): OpError? {
    val template = templates.templateOf(item.itemId) ?: return OpError.EQUIP_ITEM_NOT_FOUND
    if (template.stackable || !binding.enchantment.fit.admits(template)) return OpError.ALTAR_ITEM_DOES_NOT_FIT

    return if (item.itemLevel < binding.tier.minItemLevel) OpError.ALTAR_ITEM_LEVEL_TOO_LOW else null
  }

  /** Takes the item and the ingredients off the live bag, all or none. */
  private fun take(inventory: Inventory, item: Inventory.Item, recipe: Recipe): Taken? {
    val taken = mutableListOf<Inventory.Item>()
    for (input in recipe.inputs) {
      val pile = inventory.takeAcrossPiles(input.itemId, input.amount)
      if (pile == null) {
        taken.forEach(inventory::addItem)
        return null
      }
      taken += pile
    }
    inventory.removeByUniqueId(item.uniqueId)

    return Taken(item, taken)
  }

  /** The Magic Artisan calls off their binding at [structureId]: the item and the ingredients come back. Off the tick. */
  fun callOff(artisanMasterId: Long, structureId: Long) {
    transactions.executeWithoutResult {
      jobs.findAllByStructureId(structureId).filter { it.artisanMasterId == artisanMasterId }.forEach(::refund)
    }
  }

  /** The Altar [structureId] is gone, and the binding at it with it. Off the tick. */
  fun callOffAllAt(structureId: Long) {
    transactions.executeWithoutResult { jobs.findAllByStructureId(structureId).forEach(::refund) }
  }

  /** The bindings whose time is up, with the master whose job key each one resolves on. */
  fun due(): List<Pair<Long, Long>> {
    return transactions.execute {
      jobs.findAllByEndsAtLessThanEqual(clock.instant()).map { it.id to it.artisanMasterId }
    }.orEmpty()
  }

  /** The binding at [structureId], if one runs there: what it binds, and when it ends. */
  fun at(structureId: Long): BindingJob? {
    return transactions.execute { jobs.findAllByStructureId(structureId).firstOrNull() }
  }

  /** Rolls the binding [jobId]. Off the tick, on the job key of its Magic Artisan. */
  fun resolve(jobId: Long) {
    transactions.executeWithoutResult {
      val job = jobs.findByIdOrNull(jobId) ?: return@executeWithoutResult
      val recipe = recipes.of(job.recipeId)
      val binding = recipe?.binding ?: return@executeWithoutResult refund(job)

      when {
        random.nextFloat() <= job.chance -> succeed(job, binding)
        random.nextFloat() <= job.destroyChance -> destroy(job)
        else -> failUnharmed(job)
      }
    }
  }

  private fun begin(
    artisan: Artisan,
    structureId: Long,
    recipe: Recipe,
    item: Inventory.Item,
    chance: Float,
    destroyChance: Float,
    seconds: Float,
  ): OpError? {
    return transactions.execute { status ->
      if (jobs.existsByStructureId(structureId)) return@execute OpError.ALTAR_BUSY
      if (!inventoryService.consumeAll(artisan.masterId, recipe.inputs.map { it.itemId to it.amount })) {
        return@execute OpError.CRAFT_MISSING_MATERIALS
      }

      val job = BindingJob(
        structureId = structureId,
        artisanMasterId = artisan.masterId,
        artisanName = artisan.name,
        recipeId = recipe.id,
        itemUniqueId = item.uniqueId,
        chance = chance,
        destroyChance = destroyChance,
        endsAt = clock.instant().plusMillis((seconds * 1000).toLong()),
      )
      if (inventoryService.moveToEscrow(artisan.masterId, item.itemId, item.uniqueId, 1, job.container) == null) {
        status.setRollbackOnly()
        return@execute OpError.EQUIP_ITEM_NOT_FOUND
      }
      jobs.save(job)
      LOG.debug { "Master ${artisan.masterId} binds ${recipe.identifier} into item ${item.uniqueId} for ${seconds}s" }
      null
    }
  }

  /** The one Altar enchantment the item may carry replaces any it had. */
  private fun succeed(job: BindingJob, binding: Recipe.Binding) {
    val instance = job.container.slots.firstNotNullOfOrNull { slot -> slot.itemInstance?.takeIf { it.id == job.itemUniqueId } }
    if (instance != null) {
      AltarEnchantment.IDS.forEach(instance::disenchant)
      instance.enchant(binding.enchantment.bound(binding.tier))
    }
    LOG.info { "Master ${job.artisanMasterId} bound ${binding.enchantment} at ${binding.tier} into ${job.itemUniqueId}" }
    sendBack(job)
  }

  private fun destroy(job: BindingJob) {
    job.container.takeInstance(job.itemUniqueId)?.let(itemInstances::delete)
    jobs.delete(job)
    letters.postNotice(
      job.artisanMasterId,
      SENDER_NAME,
      "The binding failed",
      "The enchantment would not hold, and the item broke apart on the Altar.",
    )
  }

  /** A failure the item lives through keeps whatever enchantment it had. */
  private fun failUnharmed(job: BindingJob) {
    letters.postNotice(
      job.artisanMasterId,
      SENDER_NAME,
      "The binding failed",
      "The enchantment would not hold. The item is unharmed and comes back to you by post.",
    )
    sendBack(job)
  }

  /** Sends the item, and the ingredients when it is called off, back by post and ends the binding. */
  private fun refund(job: BindingJob) {
    val inputs = recipes.of(job.recipeId)?.inputs.orEmpty()
    parcels.postInstant(job.artisanMasterId, SENDER_NAME) { parcel ->
      inventoryService.moveBetweenEscrows(job.container, parcel)
      inputs.forEach { inventoryService.grantInto(parcel, it.itemId, it.amount) }
    }
    jobs.delete(job)
  }

  private fun sendBack(job: BindingJob) {
    parcels.postInstant(job.artisanMasterId, SENDER_NAME) { parcel -> inventoryService.moveBetweenEscrows(job.container, parcel) }
    jobs.delete(job)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val SENDER_NAME = "Enchantment Altar"
  }
}
