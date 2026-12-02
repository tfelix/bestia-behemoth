package net.bestia.zone.crafting

import net.bestia.zone.battle.status.StatusValues
import net.bestia.zone.crafting.recycle.RecycleYield
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import org.springframework.stereotype.Service

/**
 * What a crafter's invested skill levels are worth, straight off the design docs' per-level tables.
 *
 * ### Why these are not `PassiveSkillScript`s
 *
 * [net.bestia.zone.battle.passive.PassiveSkillScript] can only mutate a
 * [net.bestia.zone.battle.status.StatusValueRecalcContext] - six attributes, speed and the regeneration
 * modifiers. `MASTER_CRAFTSMAN`, `WEAPONRY_RESEARCH` and `MASTER_SMITH` change none of those; they change a
 * *success chance*, which lives nowhere near a status value. Binding them as passives would give each a
 * script whose `apply` did nothing, which reads as "implemented" and is the failure worth not shipping.
 *
 * ### Reading levels
 *
 * Off the caster's live [KnownSkills], which is what `ActivateSkillHandler` already validates against, so
 * this asks no database on the tick thread. Skill *ids* come from [net.bestia.zone.skill.SkillIds] by
 * identifier - the numeric ids in `skills.yml` are content and this is code.
 *
 * ### One table per docs row
 *
 * Every table below is indexed by `level - 1` and is as long as the skill's `maxLevel` in
 * `master_skill_tree.yml`. Lookup clamps rather than throwing, because a level past the end of a table means
 * the catalogue raised a maxLevel, and that should degrade to the best documented value rather than kill a
 * craft in progress.
 */
@Service
class CraftBonusService(
  private val skillIds: SkillIds
) {

  private val carpentryId: Long? get() = skillIds[SkillId.M_CARPENTRY]
  private val masterCraftsmanId: Long? get() = skillIds[SkillId.M_MASTER_CRAFTSMAN]
  private val itemCustomizationId: Long? get() = skillIds[SkillId.M_ITEM_CUSTOMIZATION]
  private val oreRefinementId: Long? get() = skillIds[SkillId.M_ORE_REFINEMENT]
  private val weaponryResearchId: Long? get() = skillIds[SkillId.M_WEAPONRY_RESEARCH]
  private val masterSmithId: Long? get() = skillIds[SkillId.M_MASTER_SMITH]
  private val cookingId: Long? get() = skillIds[SkillId.M_COOKING]
  private val equipmentRepairId: Long? get() = skillIds[SkillId.M_EQUIPMENT_REPAIR]
  private val forgeWeaponId: Long? get() = skillIds[SkillId.M_FORGE_WEAPON]
  private val forgeArmorId: Long? get() = skillIds[SkillId.M_FORGE_ARMOR]
  private val upgradeEquipmentId: Long? get() = skillIds[SkillId.M_UPGRADE_EQUIPMENT]
  private val runicEtchingId: Long? get() = skillIds[SkillId.M_RUNIC_ETCHING]
  private val alchemyId: Long? get() = skillIds[SkillId.M_ALCHEMY]
  private val transmutationId: Long? get() = skillIds[SkillId.M_TRANSMUTATION]
  private val alchemyMasteryId: Long? get() = skillIds[SkillId.M_ALCHEMY_MASTERY]
  private val manaflowExpertId: Long? get() = skillIds[SkillId.M_MANAFLOW_EXPERT]
  private val magicArtisanId: Long? get() = skillIds[SkillId.M_MAGIC_ARTISAN]
  private val scavengerId: Long? get() = skillIds[SkillId.M_SCAVENGER]

  /**
   * The chance [recipe] succeeds for this crafter, clamped to [MIN_SUCCESS]..1: a recipe's base may be negative (see
   * [Recipe.baseSuccessChance]), and no attempt is ever certain to fail, which is what the docs promise.
   *
   * Which bonuses apply is decided by the recipe's *required skill*, because that is what says which kind of
   * work this is - a recipe carrying its own category field would be a second answer to the same question,
   * and the two would drift.
   *
   * [attributes] are the crafter's own, whoever crafts: a master, or a bestia working with its master's skills.
   * [bestiaLevel] is the level of the Bestia an etching binds; every other craft ignores it.
   * [itemLevel] is the base level of what the recipe makes, which Alchemy and Transmutation weigh against the
   * crafter's reliable item level; every other craft ignores it.
   */
  fun successChance(
    known: KnownSkills?,
    recipe: Recipe,
    attributes: StatusValues?,
    bestiaLevel: Int = 0,
    itemLevel: Int = 0,
  ): Float {
    val base = recipe.baseSuccessChance + attributeBonus(attributes, recipe)
    if (known == null) return base.coerceIn(MIN_SUCCESS, 1f)

    val bonus = when (recipe.requiredSkillId) {
      cookingId -> at(COOKING_SUCCESS, known.levelIn(cookingId))

      carpentryId -> at(CARPENTRY_SUCCESS, known.levelIn(carpentryId)) + masterCraftsmanSuccess(known)

      itemCustomizationId ->
        at(CUSTOMIZATION_SUCCESS, known.levelIn(itemCustomizationId)) + masterCraftsmanSuccess(known)

      oreRefinementId -> at(REFINEMENT_SUCCESS, known.levelIn(oreRefinementId))

      // Forging draws on both smithing passives plus the forge skill's own level, which the docs give no
      // table of its own - so it contributes a small per-level step rather than nothing, since a level 10
      // forge skill that bought only the right to place a forge would be a strange thing to invest ten
      // points in.
      forgeWeaponId, forgeArmorId ->
        forgingBonus(known) + at(FORGE_SUCCESS, known.levelIn(recipe.requiredSkillId))

      upgradeEquipmentId -> upgradeBonus(known)

      runicEtchingId -> at(ETCHING_SUCCESS, known.levelIn(runicEtchingId))

      alchemyId -> at(ALCHEMY_SUCCESS, known.levelIn(alchemyId)) + at(MASTERY_SUCCESS, known.levelIn(alchemyMasteryId))

      transmutationId -> at(TRANSMUTATION_SUCCESS, known.levelIn(transmutationId))

      manaflowExpertId -> at(MANAFLOW_SUCCESS, known.levelIn(manaflowExpertId))

      magicArtisanId -> at(ARTISAN_SUCCESS, known.levelIn(magicArtisanId))

      // A repair's chance is the recipe's own. The docs give Equipment Repair a max item level and no success
      // table, and inventing one here would be inventing content.
      else -> 0f
    }

    // After the clamp, so each level above the reliable one costs five points off the chance the window shows.
    val penalty = when (recipe.requiredSkillId) {
      runicEtchingId -> etchingPenalty(known, bestiaLevel)
      alchemyId, transmutationId -> brewingPenalty(known, recipe, itemLevel)
      else -> 0f
    }

    return ((base + bonus).coerceIn(MIN_SUCCESS, 1f) - penalty).coerceIn(MIN_SUCCESS, 1f)
  }

  /**
   * The chance a recycling of an item of [itemLevel] succeeds. Its own formula rather than a branch of
   * [successChance]: it weighs the item, not the recipe, and takes INT and DEX where every other craft takes DEX
   * and WIL. See [RecycleYield.chance].
   */
  fun recycleChance(known: KnownSkills?, attributes: StatusValues?, itemLevel: Int): Float {
    val scavenger = known?.levelIn(scavengerId) ?: 0

    return RecycleYield.chance(itemLevel, attributes, scavenger).coerceIn(MIN_SUCCESS, 1f)
  }

  /**
   * A steady hand and a calm mind: +2% per 10 DEX and +1% per 10 WIL. Smelting is the exception the docs make:
   * working the bellows and turning a heavy charge is physical labour, so it takes STR where every other craft
   * takes DEX.
   */
  private fun attributeBonus(attributes: StatusValues?, recipe: Recipe): Float {
    if (attributes == null) return 0f

    val hands = if (recipe.requiredSkillId == oreRefinementId) attributes.strength else attributes.dexterity

    return (hands / 10) * DEX_STEP + (attributes.willpower / 10) * WIL_STEP
  }

  /**
   * How long [recipe] actually takes, after the construction-time reduction - the only thing in the docs that
   * shortens a craft, and the reason [Recipe.craftSeconds] is a base rather than a duration.
   *
   * Cooking has its own reduction table and does not stack with Master Craftsman: the docs put the two in
   * different trees, so a crafter holding both would otherwise get a discount the design never granted. Alchemy is
   * the same with Alchemy Mastery's table: a brew is not construction.
   *
   * An etching takes the craft duration of the Bestia's level, [bestiaLevel], and an Altar binding that of the
   * item's level, passed in the same place.
   */
  fun craftSeconds(known: KnownSkills?, recipe: Recipe, bestiaLevel: Int = 0): Float {
    val base = if (recipe.runsOnItsOwn) recipe.craftSeconds * bestiaLevel * bestiaLevel else recipe.craftSeconds
    if (known == null) return base.coerceAtLeast(MIN_CRAFT_SECONDS)

    val reduction = when (recipe.requiredSkillId) {
      cookingId -> at(COOKING_TIME_REDUCTION, known.levelIn(cookingId))
      alchemyId -> at(MASTERY_TIME_REDUCTION, known.levelIn(alchemyMasteryId))
      else -> at(MASTER_CRAFTSMAN_TIME_REDUCTION, known.levelIn(masterCraftsmanId))
    }

    // Floored rather than allowed to reach zero: a craft resolving in the tick it started would never show a
    // progress bar, and `Crafting` requires a positive duration.
    return (base * (1f - reduction)).coerceAtLeast(MIN_CRAFT_SECONDS)
  }

  /**
   * The highest item tier this crafter can reach with [recipe], or [NO_ITEM_LEVEL_CAP] for work the design docs
   * put no ceiling on.
   *
   * Two skills have a ceiling and the rest do not, which is exactly what the docs say - Carpentry climbs from
   * 10 to "100+" and Equipment Repair from 20 to "100+". The `+` is the interesting part and is read literally: at
   * full rank the ceiling is gone rather than sitting at a hundred, because a table that ends in a plus sign is
   * saying the master has stopped being the limit.
   *
   * Inventing a ceiling for the other seven would be inventing content, so they get none - a forge with no
   * documented reach forges whatever it has a recipe for.
   */
  fun maxItemLevel(known: KnownSkills?, recipe: Recipe): Int = when (recipe.requiredSkillId) {
    carpentryId ->
      ceilingAt(CARPENTRY_ITEM_LEVEL_STEP, CARPENTRY_UNCAPPED_AT, rankIn(known, carpentryId))

    equipmentRepairId ->
      ceilingAt(REPAIR_ITEM_LEVEL_STEP, REPAIR_UNCAPPED_AT, rankIn(known, equipmentRepairId))

    else -> NO_ITEM_LEVEL_CAP
  }

  /**
   * How high the random stats of a copy made through [recipe] may lift its level: the crafter's reliable item
   * level for the recipe's skill (ten a rank, none at rank ten), and no more than its main material + 20.
   */
  fun rollCap(known: KnownSkills?, recipe: Recipe, materialLevel: Int): Int {
    val reach = ceilingAt(ROLL_ITEM_LEVEL_STEP, ROLL_UNCAPPED_AT, rankIn(known, recipe.requiredSkillId))

    return minOf(reach, materialLevel + MATERIAL_ROLL_HEADROOM)
  }

  /**
   * A linear ceiling that disappears at [uncappedAt].
   *
   * Rank 0 gets a ceiling of 0 rather than [step], so a crafter who has not taken the skill cannot reach even
   * a tier-1 item through it - reaching this without the skill means a bug let the craft through.
   */
  private fun ceilingAt(step: Int, uncappedAt: Int, level: Int): Int = when {
    level <= 0 -> 0
    level >= uncappedAt -> NO_ITEM_LEVEL_CAP
    else -> step * level
  }

  /** The highest Bestia level Runic Etching binds at its full chance: ten a rank, no limit at rank ten. */
  fun reliableBestiaLevel(known: KnownSkills?): Int =
    ceilingAt(RELIABLE_BESTIA_LEVEL_STEP, RELIABLE_BESTIA_UNCAPPED_AT, rankIn(known, runicEtchingId))

  /**
   * The highest item level Alchemy or Transmutation (whichever [recipe] needs) makes at its full chance: ten a rank,
   * no limit at rank ten, the docs' "100+".
   */
  fun reliableItemLevel(known: KnownSkills?, recipe: Recipe): Int =
    ceilingAt(RELIABLE_ITEM_LEVEL_STEP, RELIABLE_ITEM_UNCAPPED_AT, rankIn(known, recipe.requiredSkillId))

  /** No hard cap: every item level above the reliable one costs five points, as an etching's Bestia level does. */
  private fun brewingPenalty(known: KnownSkills, recipe: Recipe, itemLevel: Int): Float {
    val levelsAbove = (itemLevel - reliableItemLevel(known, recipe)).coerceAtLeast(0)

    return levelsAbove * BREWING_PENALTY_PER_LEVEL
  }

  /** No hard cap, as with forging: every Bestia level above the reliable one costs a little more chance. */
  private fun etchingPenalty(known: KnownSkills, bestiaLevel: Int): Float {
    val levelsAbove = (bestiaLevel - reliableBestiaLevel(known)).coerceAtLeast(0)

    return levelsAbove * ETCHING_PENALTY_PER_LEVEL
  }

  /**
   * How many rune slots this crafter's Item Customization allows in one item, or 0 without the skill.
   *
   * A hard cap rather than a bonus: the docs' table reads "max slots", so a level 3 crafter cannot cut a
   * second slot however lucky they get.
   */
  fun maxSlots(known: KnownSkills?): Int {
    val level = known?.levelIn(itemCustomizationId) ?: 0
    if (level <= 0) return 0

    return at(CUSTOMIZATION_MAX_SLOTS, level)
  }

  /**
   * The chance a failed slot-cut destroys the item outright.
   *
   * Falls back to the *worst* row rather than to zero for a crafter with no Item Customization, because
   * reaching this without the skill means a bug let the craft through, and the safe reading of a bug is not
   * "no risk".
   */
  fun destroyChance(known: KnownSkills?): Float {
    val level = known?.levelIn(itemCustomizationId) ?: 1

    return at(CUSTOMIZATION_DESTROY_CHANCE, level.coerceAtLeast(1))
  }

  /** The chance a failed Altar binding destroys its item: 40% at Magic Artisan 1, 3% less a level, 13% at 10. */
  fun bindingDestroyChance(known: KnownSkills?): Float {
    val level = known?.levelIn(magicArtisanId) ?: 1

    return at(ARTISAN_DESTROY_CHANCE, level.coerceAtLeast(1))
  }

  /** Master Craftsman's flat success contribution, which every workbench craft gets. */
  private fun masterCraftsmanSuccess(known: KnownSkills) =
    at(MASTER_CRAFTSMAN_SUCCESS, known.levelIn(masterCraftsmanId))

  private fun forgingBonus(known: KnownSkills) =
    at(RESEARCH_FORGING, known.levelIn(weaponryResearchId)) + at(SMITH_FORGING, known.levelIn(masterSmithId))

  private fun upgradeBonus(known: KnownSkills) =
    at(RESEARCH_UPGRADE, known.levelIn(weaponryResearchId)) + at(SMITH_UPGRADE, known.levelIn(masterSmithId))

  /**
   * The level held in a skill that may not exist in the catalogue at all.
   *
   * A null id means `skills.yml` has no such identifier, which is a content error rather than a reason to
   * fail a craft - it degrades to "does not know it", exactly as an uninvested skill does.
   */
  private fun KnownSkills.levelIn(skillId: Long?): Int = skillId?.let { levelOf(it) } ?: 0

  /** Rank 0 for a caller with no skills at all, which is every one of them until a master is resolved. */
  private fun rankIn(known: KnownSkills?, skillId: Long?): Int = known?.levelIn(skillId) ?: 0

  private fun <T> at(table: List<T>, level: Int, zero: T): T =
    if (level <= 0) zero else table[(level - 1).coerceAtMost(table.size - 1)]

  private fun at(table: List<Float>, level: Int): Float = at(table, level, 0f)

  private fun at(table: List<Int>, level: Int): Int = at(table, level, 0)

  companion object {
    /** The floor on any chance: "never entirely impossible", the docs' own clamp. */
    const val MIN_SUCCESS = 0.01f

    private const val DEX_STEP = 0.02f
    private const val WIL_STEP = 0.01f

    /** See [craftSeconds]. */
    const val MIN_CRAFT_SECONDS = 0.1f

    /**
     * No ceiling at all - what [maxItemLevel] answers for the seven skills the docs give no table.
     *
     * [Int.MAX_VALUE] rather than a large number, so a comparison against it can never be accidentally
     * meaningful: there is no item tier that could sit above it.
     */
    const val NO_ITEM_LEVEL_CAP = Int.MAX_VALUE

    /** Cooking Lv.1-3: +0%, +20%, +40% success and -0%, -20%, -40% time. */
    private val COOKING_SUCCESS = listOf(0.0f, 0.2f, 0.4f)
    private val COOKING_TIME_REDUCTION = listOf(0.0f, 0.2f, 0.4f)

    /** Carpentry Lv.1-10: +5% per level, reaching +50%. */
    private val CARPENTRY_SUCCESS = (1..10).map { it * 0.05f }

    /** Master Craftsman Lv.1-5: +2% per level success, -10% per level construction time. */
    private val MASTER_CRAFTSMAN_SUCCESS = (1..5).map { it * 0.02f }
    private val MASTER_CRAFTSMAN_TIME_REDUCTION = (1..5).map { it * 0.10f }

    /** Item Customization Lv.1-10: +10% per level, reaching +100%. */
    private val CUSTOMIZATION_SUCCESS = (1..10).map { it * 0.10f }

    /** Item Customization Lv.1-10: 30% destroy chance falling to 12%, two points a level. */
    private val CUSTOMIZATION_DESTROY_CHANCE = (1..10).map { 0.30f - (it - 1) * 0.02f }

    /** Item Customization: one slot up to Lv.3, three from Lv.4. */
    private val CUSTOMIZATION_MAX_SLOTS = listOf(1, 1, 1, 3, 3, 3, 3, 3, 3, 3)

    /** Ore Refinement Lv.1-3: +30% per level. */
    private val REFINEMENT_SUCCESS = listOf(0.30f, 0.60f, 0.90f)

    /** Forge Weapon / Forge Armor Lv.1-10, the docs being silent - see [successChance]. */
    private val FORGE_SUCCESS = (1..10).map { it * 0.02f }

    /** Weaponry Research Lv.1-5: +8% a level on upgrades, +2% a level on forging. */
    private val RESEARCH_UPGRADE = (1..5).map { it * 0.08f }
    private val RESEARCH_FORGING = (1..5).map { it * 0.02f }

    /** Master Smith Lv.1-5: +5% a level on both forging and upgrading. */
    private val SMITH_FORGING = (1..5).map { it * 0.05f }
    private val SMITH_UPGRADE = (1..5).map { it * 0.05f }

    /** Carpentry Lv.1-10: item tier 10 rising to "100+", so ten a level and no ceiling at full rank. */
    private const val CARPENTRY_ITEM_LEVEL_STEP = 10
    private const val CARPENTRY_UNCAPPED_AT = 10

    /** Forge Weapon / Forge Armor's "Reliable Item Level": 10 a rank, "100+" at rank ten. */
    private const val ROLL_ITEM_LEVEL_STEP = 10
    private const val ROLL_UNCAPPED_AT = 10
    private const val MATERIAL_ROLL_HEADROOM = 20

    /** Runic Etching Lv.1-10: +5% a level, reliable up to Bestia level 10 a level, "100+" at full rank. */
    private val ETCHING_SUCCESS = (1..10).map { it * 0.05f }
    private const val RELIABLE_BESTIA_LEVEL_STEP = 10
    private const val RELIABLE_BESTIA_UNCAPPED_AT = 10
    private const val ETCHING_PENALTY_PER_LEVEL = 0.05f

    /** Alchemy and Transmutation Lv.1-10: +5% a level, reliable up to item level 10 a level, "100+" at full rank. */
    private val ALCHEMY_SUCCESS = (1..10).map { it * 0.05f }
    private val TRANSMUTATION_SUCCESS = (1..10).map { it * 0.05f }

    // Manaflow Expert Lv.1-5: +4% a level, the skill text.
    private val MANAFLOW_SUCCESS = (1..5).map { it * 0.04f }

    // Magic Artisan Lv.1-10: +4% a level, and a failed binding destroys the item at 40% falling 3% a level to 13%.
    private val ARTISAN_SUCCESS = (1..10).map { it * 0.04f }
    private val ARTISAN_DESTROY_CHANCE = (1..10).map { 0.40f - (it - 1) * 0.03f }
    private const val RELIABLE_ITEM_LEVEL_STEP = 10
    private const val RELIABLE_ITEM_UNCAPPED_AT = 10
    private const val BREWING_PENALTY_PER_LEVEL = 0.05f

    /** Alchemy Mastery Lv.1-5: +5% a level on Alchemy's chance, -10% a level on its brewing time. */
    private val MASTERY_SUCCESS = (1..5).map { it * 0.05f }
    private val MASTERY_TIME_REDUCTION = (1..5).map { it * 0.10f }

    /** Equipment Repair Lv.1-5: item tier 20 rising to "100+", so twenty a level and no ceiling at full rank. */
    private const val REPAIR_ITEM_LEVEL_STEP = 20
    private const val REPAIR_UNCAPPED_AT = 5
  }
}
