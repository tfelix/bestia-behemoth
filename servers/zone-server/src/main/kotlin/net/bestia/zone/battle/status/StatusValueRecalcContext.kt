package net.bestia.zone.battle.status

import net.bestia.zone.battle.gear.ToolKind
import net.bestia.zone.battle.gear.ToolTerm
import net.bestia.zone.battle.gear.ArmorType
import net.bestia.zone.battle.gear.WeaponType
import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.battle.damage.DamageModifiers
import net.bestia.zone.battle.damage.HitForm
import net.bestia.zone.battle.damage.HitReach
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.RangedWeapon
import net.bestia.zone.battle.ecs.status.BaseStatusValues

/**
 * Mutable working set a [StatusEffectScript] writes into while
 * [net.bestia.zone.battle.ecs.effects.StatusValueRecalcSystem] rebuilds an entity's effective
 * status values from scratch. Seeded from the entity's permanent attributes - a master's
 * [BaseStatusValues], a mob's species - plus whatever other base values feed
 * into the recalc (currently just [baseSpeed]); starts equal to the unbuffed values, then every
 * learned passive skill, worn item and active effect mutates it in turn.
 *
 * The regeneration modifiers are the one part not seeded from a base value: they start neutral and
 * only accumulate contributions, because the *base* regeneration rate is derived separately by
 * [RegenerationCalculator] from the pool size and attributes at the moment regen actually ticks.
 * They are exposed as [RegenModifier] values with `private set` plus `add*` methods rather than as
 * mutable fields, so one script cannot silently discard another's contribution by assigning.
 *
 * The four combat terms - [attack], [magicAttack], [hardDefense], [hardMagicDefense] - start at zero for
 * the same reason and are protected the same way. There is no *base* weapon or equipment defence to seed
 * them from: a bare-handed fighter's power is the attribute-derived term the damage formula computes
 * separately, and armour that is not worn contributes nothing rather than a baseline.
 */
class StatusValueRecalcContext(
  base: StatusValues,
  baseSpeed: Float
) {

  /** For an owner, whose permanent attributes live in a [BaseStatusValues] component of their own. */
  constructor(base: BaseStatusValues, baseSpeed: Float) : this(base.toAttributes(), baseSpeed)

  var strength: Int = base.strength
  var intelligence: Int = base.intelligence
  var vitality: Int = base.vitality
  var dexterity: Int = base.dexterity
  var willpower: Int = base.willpower
  var agility: Int = base.agility
  var speed: Float = baseSpeed

  var attack: Int = 0
    private set

  var magicAttack: Int = 0
    private set

  var hardDefense: Int = 0
    private set

  var hardMagicDefense: Int = 0
    private set

  var hit: Int = 0
    private set

  var flee: Int = 0
    private set

  var crit: Int = 0
    private set

  /** Percentage points on top of the formula's max HP and max mana: the docs' `HPModPerc` / `ManaModPerc`. */
  var maxHpPercent: Int = 0
    private set

  var maxManaPercent: Int = 0
    private set

  /** Percentage points of damage removed per element, keyed by the element without its level. */
  var elementResistance: Map<Element, Int> = emptyMap()
    private set

  /** Percentage points taken off every cast time. */
  var castTimeReduction: Int = 0
    private set

  /** Percent faster every skill cooldown runs out, see `SkillCooldownService`. */
  var cooldownRecoveryPercent: Int = 0
    private set

  fun addCooldownRecovery(percent: Int) {
    cooldownRecoveryPercent += percent
  }

  /** Percent more of all EXP gained, from kills, quests and crafts alike. */
  var expGainPercent: Int = 0
    private set

  fun addExpGain(percent: Int) {
    expGainPercent += percent
  }

  /** The element every hit on this entity is weighed against instead of its own, like a freeze's Water 1. */
  var elementOverride: Element? = null

  /** The element a plain melee blow hits with instead of Normal, like a blessed weapon's Holy. */
  var weaponElement: Element? = null

  /** Damage reduction points added to both hard defences, see [DefenseValues.withHardDefenseRaisedBy]. */
  var defensePercent: Int = 0
    private set

  /** Percent of the physical defence taken away, see [DefenseValues.withPhysicalDefenseCutBy]. */
  var defenseCutPercent: Int = 0
    private set

  /** Percentage points on top of the resolved attack, hit rate and attack speed. */
  var attackPercent: Int = 0
    private set

  /** Percentage points on top of the magic attack alone, beside [attackPercent]. */
  var magicAttackPercent: Int = 0
    private set

  var hitPercent: Int = 0
    private set

  var aspdPercent: Int = 0
    private set

  /** Percentage points on every heal this entity receives, see `Healing`. */
  var healReceivedPercent: Int = 0
    private set

  /** Refinement of the weapon in hand. It scales the weapon term of the damage formula, not the total. */
  var weaponUpgradeLevel: Int = 0

  /** ATK of a second weapon in the left hand. It strikes in a blow of its own, so it is kept apart from [attack]. */
  var offHandAttack: Int = 0
    private set
  var offHandUpgradeLevel: Int = 0

  /** How hard the second weapon strikes, in percent of a blow; 0 while nothing lets it swing. Set by Dual Wield. */
  var offHandDamagePercent: Int = 0

  var rangedWeapon: RangedWeapon? = null

  /**
   * What the entity holds and wears, for a passive that only counts with the right gear - Iron Fist with fist
   * weapons, Heavy Armor Mastery in plate. Filled by the equipment before the passives run.
   */
  var heldWeaponType: WeaponType? = null
  var heldTool: ToolKind? = null
  var offHandWeaponType: WeaponType? = null
  var bodyArmorType: ArmorType? = null

  /** The weight of a shield in the left hand, null for no shield. */
  var shieldArmorType: ArmorType? = null

  /** The weight of every worn piece that has one, the shield included. */
  var wornArmorTypes: List<ArmorType> = emptyList()

  var hpRegen: RegenModifier = RegenModifier()
    private set

  /** Potency's Focus term: what gear and buffs add to the strength of this entity's casts. Capped when used. */
  var potencyFocus: Int = 0

  /** See [DamageModifiers]: bonuses to damage dealt and reductions to damage taken, by the other side. */
  var damageModifiers: DamageModifiers = DamageModifiers.NONE
    private set

  var manaRegen: RegenModifier = RegenModifier()
    private set

  var staminaRegen: RegenModifier = RegenModifier()
    private set

  /**
   * Adds to this entity's HP regeneration: [flat] extra points per tick, and/or [percent] percentage
   * points on top of the resolved rate. Named arguments are the point of the signature - `flat` and
   * `percent` are trivially transposed at a call site, and `addHpRegen(percent = 3 * level)` cannot
   * be misread the way a positional `3 * level` could.
   */
  fun addHpRegen(flat: Int = 0, percent: Int = 0) {
    hpRegen = hpRegen.plus(flat = flat, percent = percent)
  }

  /** HP and mana keep regenerating in combat, where they would otherwise stop. */
  fun regenerateInCombat() {
    hpRegen = hpRegen.copy(inCombat = true)
    manaRegen = manaRegen.copy(inCombat = true)
  }

  /** Percent less stamina a skill costs, and percent less the weather and the road drain. */
  var staminaCostReduction: Int = 0
  var staminaDrainReduction: Int = 0

  /** Moving while casting at this share of the walking speed, in percent; 0 means a move breaks the cast. */
  var castMovePercent: Int = 0

  /** Percent chance a blow does not interrupt a cast. */
  var castInterruptResistance: Int = 0

  /** Statuses this entity shrugs off while the source of the immunity lasts, beside its species' own. */
  var statusImmunities: Set<StatusEffectId> = emptySet()

  fun addStatusImmunities(vararg effects: StatusEffectId) {
    statusImmunities = statusImmunities + effects
  }

  /** Percentage points of resistance to a status, beside what the attributes give. See `StatusResistance`. */
  var statusResistance: Map<StatusEffectId, Int> = emptyMap()
    private set

  fun addStatusResistance(effect: StatusEffectId, percent: Int) {
    statusResistance = statusResistance + (effect to (statusResistance[effect] ?: 0) + percent)
  }

  /** Percent chance a swing that lands puts a status on its target, like a stunning mace. See `GearSwingStatuses`. */
  var swingStatusChance: Map<StatusEffectId, Int> = emptyMap()
    private set

  fun addSwingStatusChance(effect: StatusEffectId, percent: Int) {
    swingStatusChance = swingStatusChance + (effect to (swingStatusChance[effect] ?: 0) + percent)
  }

  /** Walks on ground nobody made, see `OffRoadSystem`. Filled before the passives run. */
  var walksOffRoad: Boolean = false

  /** Percent more speed off the roads. Set by Trailblazer, which also tells `OffRoadSystem` to watch the ground. */
  var offRoadSpeedPercent: Int = 0

  /** Percent more damage against the prey of the owner's Hunter's Mark. Set on a bestia by Pack Hunt. */
  var markedPreyDamagePercent: Int = 0

  /** Tiles a throw reaches beyond the skill's own range. Set by Vulture's Eye while a thrown weapon is in hand. */
  var throwReachTiles: Int = 0

  /** Percent per [ToolTerm], from the essences in the tool in hand. */
  var toolTerms: Map<ToolTerm, Int> = emptyMap()
    private set

  fun addToolTerm(term: ToolTerm, percent: Int) {
    toolTerms = toolTerms + (term to (toolTerms[term] ?: 0) + percent)
  }

  /** Percent less of a wild creature's sight radius at which it notices this entity. Set by Camouflage. */
  var noticeRangeCutPercent: Int = 0

  /** Percent more weight the entity can carry, beside what strength and vitality give. */
  var carryCapacityPercent: Int = 0

  /** Percent chance the shield catches a weapon blow whole, see `ShieldGuard`. */
  var blockChancePercent: Int = 0

  /** Cannot be pushed back by a blow or a blast. A dash of its own still moves it. */
  var knockbackImmune: Boolean = false

  /** Shrugs off every harmful status effect, not just the ones in [statusImmunities]. */
  var immuneToDebuffs: Boolean = false

  /** Kinds of wild creature that never pick a fight with this entity, though they still fight back. */
  var unnoticedByWild: Set<BestiaKind> = emptySet()

  /** A master who dies keeps all of its EXP. */
  var keepsExpOnDeath: Boolean = false

  /** As [lastStandCooldownSeconds], for a Bestia wearer only. */
  var bestiaLastStandCooldownSeconds: Int = 0

  /** A melee swing also strikes every foe next to its target. */
  var meleeSplash: Boolean = false

  /** Percent chance a landed swing drops a target that is no boss to 1 HP. */
  var doomChancePercent: Int = 0

  /** Percent less mana every skill costs. */
  var manaCostCutPercent: Int = 0

  /** Every ninth spell is instant and costs no mana. */
  var everyNinthSpellFree: Boolean = false

  /** Percent of each melee weapon blow taken that hits its attacker too. */
  var meleeReflectPercent: Int = 0

  /** The first blow or spell taken in this many seconds does no damage; 0 for none. */
  var firstHitAbsorbSeconds: Int = 0

  /** Percent chance a spell aimed at this entity alone bounces back to its caster. */
  var spellBouncePercent: Int = 0

  /** No spell can be aimed at this entity, a friend's heal or buff included. */
  var untargetableBySpells: Boolean = false

  /** What the boss essences worn here give to those around. */
  var essenceAuras: Set<EssenceAura> = emptySet()

  /** Attacks a boss essence casts by itself when its wearer strikes or is struck. */
  var essenceCasts: List<EssenceCast> = emptyList()

  /** Buffs a Reflex essence may cast on this entity when a blow or spell lands on it. */
  var reflexes: List<EssenceSkill> = emptyList()
    private set

  fun addReflex(reflex: EssenceSkill) {
    reflexes = reflexes + reflex
  }

  /** Attacks a Learned Trick essence lets this entity cast at will. */
  var learnedTricks: List<EssenceSkill> = emptyList()
    private set

  fun addLearnedTrick(trick: EssenceSkill) {
    learnedTricks = learnedTricks + trick
  }

  /** Per mille of the damage this entity deals that comes back to it as HP. Set by a Leech essence. */
  var leechPermille: Int = 0

  /** Percentage points on the catch chance of the traps this entity sets. Set by a Tamer essence. */
  var catchChancePoints: Int = 0

  /** The worn armor cannot be stripped. Set by a Coated essence, which only an armor takes. */
  var armorUnstrippable: Boolean = false

  /** A blow that would kill leaves 1 HP instead, once per this many seconds; 0 for never. Set by Unbreakable. */
  var lastStandCooldownSeconds: Int = 0

  /** Above half its HP, a stun lasts half as long and a knockback goes half as far. Set by Unbreakable. */
  var halvesStunAndKnockback: Boolean = false

  // The Magic Artisan's Altar enchantments that need a hook of their own, see `item.enchant.AltarEnchantment`.

  /** Per mille of the damage this entity deals that comes back to it as mana. Set by Manathirst. */
  var manaLeechPermille: Int = 0

  /** Per mille chance to cancel a spell aimed at this entity alone. Set by Spell Parry. */
  var spellParryPermille: Int = 0

  /** Percent more damage this master's own Bestias deal near it. Set by Pack Bond. */
  var packBondPercent: Int = 0

  /** Per mille of its max HP this entity regains every 10 s, in a fight too. Set by Rejuvenation. */
  var rejuvenationPermille: Int = 0

  /** A dodged blow blinks it away, once per this many seconds; 0 for never. Set by Riftstep. */
  var riftstepCooldownSeconds: Int = 0

  /** Percent of its max mana a kill draws out of the land into it; 0 for none. Set by Rift Siphon. */
  var riftSiphonManaPercent: Int = 0

  // What a special piece of gear does beyond its stats, see `item.equip.script`.

  /** What a cursed piece does to its own wearer now and then, see `GearBacklashSystem`. */
  var gearBacklashes: List<GearBacklash> = emptyList()
    private set

  fun addBacklash(backlash: GearBacklash) {
    gearBacklashes = gearBacklashes + backlash
  }

  /** Percent of its max HP a kill gives back, see `GearKillSystem`. */
  var killHealPercent: Int = 0

  /** Percent better prices at a shop, beside Haggling and within the same bounds. */
  var shopSharePercent: Int = 0

  /** How far the worn gear itself glows in the dark, in metres; the brightest piece counts. */
  var glowMetres: Int = 0

  /** Stops natural regeneration outright; percentages add up, so -100% alone cannot promise that. */
  fun blockRegen(hp: Boolean = false, mana: Boolean = false) {
    if (hp) hpRegen = hpRegen.copy(blocked = true)
    if (mana) manaRegen = manaRegen.copy(blocked = true)
  }

  fun addManaRegen(flat: Int = 0, percent: Int = 0) {
    manaRegen = manaRegen.plus(flat = flat, percent = percent)
  }

  fun addStaminaRegen(flat: Int = 0, percent: Int = 0) {
    staminaRegen = staminaRegen.plus(flat = flat, percent = percent)
  }

  /**
   * Adds flat attack power, the term a weapon carries.
   *
   * **Un-refined**: `Weapon.physicalAtk` already adds the refinement on top, so a script that scaled this by its
   * own upgrade level would charge for refinement twice, and the curve would then live in as many places as there
   * are weapons.
   */
  fun addAttack(atk: Int = 0, matk: Int = 0) {
    attack += atk
    magicAttack += matk
  }

  /** Runs [wearOffHand], booking the ATK it adds to the second weapon instead of the main one. */
  fun bookAttackToOffHand(wearOffHand: () -> Unit) {
    val mainAttack = attack
    wearOffHand()
    offHandAttack += attack - mainAttack
    attack = mainAttack
  }

  /** Adds to the docs' `HitModSum`, `FleeModSum` and the CRIT bonus, on top of the attribute-derived values. */
  fun addAccuracy(hit: Int = 0, flee: Int = 0, crit: Int = 0) {
    this.hit += hit
    this.flee += flee
    this.crit += crit
  }

  fun addMaxPools(hpPercent: Int = 0, manaPercent: Int = 0) {
    maxHpPercent += hpPercent
    maxManaPercent += manaPercent
  }

  fun addElementResistance(element: Element, percent: Int) {
    val base = element.base
    elementResistance = elementResistance + (base to (elementResistance[base] ?: 0) + percent)
  }

  fun addPercent(attack: Int = 0, defense: Int = 0, hit: Int = 0, aspd: Int = 0, healReceived: Int = 0) {
    attackPercent += attack
    defensePercent += defense
    hitPercent += hit
    aspdPercent += aspd
    healReceivedPercent += healReceived
  }

  fun cutDefense(percent: Int) {
    defenseCutPercent += percent
  }

  /** Percent of the soft magic defence taken away, see [DefenseValues.withSoftMagicDefenseCutBy]. */
  var magicDefenseCutPercent: Int = 0
    private set

  fun cutMagicDefense(percent: Int) {
    magicDefenseCutPercent += percent
  }

  fun addMagicAttackPercent(percent: Int) {
    magicAttackPercent += percent
  }

  /** Percent more damage from the spells of raw mana, Soul Break and Mindbreak, see Arcane Mastery. */
  var arcaneDamagePercent: Int = 0

  /** More damage dealt to a [kind], an [element], a boss, the unholy or [anyTarget], in percent; see [DamageModifiers]. */
  fun addDamageDealt(
    percent: Int,
    kind: BestiaKind? = null,
    element: Element? = null,
    boss: Boolean = false,
    unholy: Boolean = false,
    anyTarget: Boolean = false,
  ) {
    val current = damageModifiers
    damageModifiers = current.copy(
      dealtVsKind = if (kind != null) current.dealtVsKind.plusPercent(kind, percent) else current.dealtVsKind,
      dealtVsElement = if (element != null) current.dealtVsElement.plusPercent(element.base, percent) else current.dealtVsElement,
      dealtVsBoss = if (boss) current.dealtVsBoss + percent else current.dealtVsBoss,
      dealtVsUnholy = if (unholy) current.dealtVsUnholy + percent else current.dealtVsUnholy,
      dealtVsAny = if (anyTarget) current.dealtVsAny + percent else current.dealtVsAny,
    )
  }

  /**
   * Less damage taken, in percent: from a [kind], a boss or the unholy, of a [form] (physical, magic) or [reach]
   * (melee, ranged), or from [anyHit]. Iron Skin is `addDamageTaken(3 * level, form = HitForm.PHYSICAL)`. See
   * [DamageModifiers].
   */
  fun addDamageTaken(
    percent: Int,
    kind: BestiaKind? = null,
    boss: Boolean = false,
    form: HitForm? = null,
    reach: HitReach? = null,
    unholy: Boolean = false,
    anyHit: Boolean = false,
  ) {
    val current = damageModifiers
    damageModifiers = current.copy(
      takenFromKind = if (kind != null) current.takenFromKind.plusPercent(kind, percent) else current.takenFromKind,
      takenFromBoss = if (boss) current.takenFromBoss + percent else current.takenFromBoss,
      takenFromUnholy = if (unholy) current.takenFromUnholy + percent else current.takenFromUnholy,
      takenByForm = if (form != null) current.takenByForm.plusPercent(form, percent) else current.takenByForm,
      takenByReach = if (reach != null) current.takenByReach.plusPercent(reach, percent) else current.takenByReach,
      takenFromAnyHit = if (anyHit) current.takenFromAnyHit + percent else current.takenFromAnyHit,
    )
  }

  private fun <K> Map<K, Int>.plusPercent(key: K, percent: Int): Map<K, Int> {
    return this + (key to (this[key] ?: 0) + percent)
  }

  fun addCastTimeReduction(percent: Int) {
    castTimeReduction += percent
  }

  /**
   * Adds equipment ("hard") defence, in percentage points of damage removed - 3 means 3% less. Ragnarok
   * Online's pre-renewal split, which the rest of the damage package already follows: this is the
   * multiplicative kind, and the flat kind is derived from attributes by
   * [net.bestia.zone.battle.status.DefenseValues] rather than contributed here.
   */
  fun addDefense(hardDefense: Int = 0, hardMagicDefense: Int = 0) {
    this.hardDefense += hardDefense
    this.hardMagicDefense += hardMagicDefense
  }
}
