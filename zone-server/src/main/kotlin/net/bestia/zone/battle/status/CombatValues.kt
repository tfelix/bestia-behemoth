package net.bestia.zone.battle.status

import net.bestia.zone.battle.NaturalArmor
import net.bestia.zone.battle.gear.ArmorType
import net.bestia.zone.battle.gear.WeaponType
import net.bestia.zone.battle.gear.ToolKind
import net.bestia.zone.battle.gear.ToolTerm
import net.bestia.zone.battle.damage.DamageModifiers
import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.Weapon

/**
 * What a fight reads of an entity, resolved by `StatusValueRecalcSystem` whenever an attribute, level, worn item or
 * effect changes instead of being rebuilt per swing. Valid for the level it was resolved at.
 *
 * Immutable so it can be shared: every unbuffed mob of a species resolves to an equal value, which
 * [CombatValuesPool] turns into one instance.
 */
data class CombatValues(
  /** Permanent attributes - a species', or a master's invested ones. What the recalc starts from. */
  val base: StatusValues,

  /** [base] with passives, gear and effects applied; the same instance as [base] when none apply. */
  val attributes: StatusValues,

  val derived: DerivedStatusValues,

  val defense: DefenseValues,

  /** [Weapon.NONE] when bare-handed. */
  val weapon: Weapon,

  /** A second weapon in the left hand, or null; see [StatusValueRecalcContext.offHandAttack]. */
  val offHandWeapon: Weapon? = null,

  /** See [StatusValueRecalcContext.offHandDamagePercent]. */
  val offHandDamagePercent: Int = 0,

  /** Percentage points of damage removed per base element, see [Element.base]. */
  val elementResistance: Map<Element, Int> = emptyMap(),

  /** Percentage points taken off every cast time. */
  val castTimeReduction: Int = 0,

  /** See [StatusValueRecalcContext.cooldownRecoveryPercent]. */
  val cooldownRecoveryPercent: Int = 0,

  /** See [StatusValueRecalcContext.expGainPercent]. */
  val expGainPercent: Int = 0,

  /** See [StatusValueRecalcContext.elementOverride]. */
  val elementOverride: Element? = null,

  /** Percentage points on top of the attack speed, see [AttackSpeed.delaySeconds]. */
  val aspdPercent: Int = 0,

  /** Percentage points on every heal received, see `Healing`. */
  val healReceivedPercent: Int = 0,

  /** See [StatusValueRecalcContext.weaponElement]. */
  val weaponElement: Element? = null,

  /** See [DamageModifiers]. */
  val damageModifiers: DamageModifiers = DamageModifiers.NONE,

  /** See [StatusValueRecalcContext.potencyFocus]. */
  val potencyFocus: Int = 0,

  /** See [StatusValueRecalcContext.staminaCostReduction] and the fields below it. */
  val staminaCostReduction: Int = 0,
  val staminaDrainReduction: Int = 0,
  val castMovePercent: Int = 0,
  val castInterruptResistance: Int = 0,
  val statusImmunities: Set<StatusEffectId> = emptySet(),
  val statusResistance: Map<StatusEffectId, Int> = emptyMap(),
  val swingStatusChance: Map<StatusEffectId, Int> = emptyMap(),
  val blockChancePercent: Int = 0,
  val knockbackImmune: Boolean = false,
  val immuneToDebuffs: Boolean = false,
  val armorUnstrippable: Boolean = false,
  val catchChancePoints: Int = 0,
  val leechPermille: Int = 0,
  val reflexes: List<EssenceSkill> = emptyList(),
  val essenceCasts: List<EssenceCast> = emptyList(),
  val essenceAuras: Set<EssenceAura> = emptySet(),
  val unnoticedByWild: Set<BestiaKind> = emptySet(),
  val keepsExpOnDeath: Boolean = false,
  val bestiaLastStandCooldownSeconds: Int = 0,
  val meleeSplash: Boolean = false,
  val doomChancePercent: Int = 0,
  val manaCostCutPercent: Int = 0,
  val everyNinthSpellFree: Boolean = false,
  val meleeReflectPercent: Int = 0,
  val firstHitAbsorbSeconds: Int = 0,
  val spellBouncePercent: Int = 0,
  val untargetableBySpells: Boolean = false,
  val learnedTricks: List<EssenceSkill> = emptyList(),
  val lastStandCooldownSeconds: Int = 0,
  val halvesStunAndKnockback: Boolean = false,
  val manaLeechPermille: Int = 0,
  val spellParryPermille: Int = 0,
  val packBondPercent: Int = 0,
  val rejuvenationPermille: Int = 0,
  val riftstepCooldownSeconds: Int = 0,
  val riftSiphonManaPercent: Int = 0,
  val carryCapacityPercent: Int = 0,
  val arcaneDamagePercent: Int = 0,
  val noticeRangeCutPercent: Int = 0,
  val offRoadSpeedPercent: Int = 0,
  val markedPreyDamagePercent: Int = 0,
  val throwReachTiles: Int = 0,
  val toolTerms: Map<ToolTerm, Int> = emptyMap(),
  val gearBacklashes: List<GearBacklash> = emptyList(),
  val killHealPercent: Int = 0,
  val shopSharePercent: Int = 0,
  val glowMetres: Int = 0,

  /** What is held in the right hand, for a rule about it: a tree falls only to an axe or a felling tool. */
  val heldWeaponType: WeaponType? = null,
  val heldTool: ToolKind? = null,

  /** The weight of the shield in the left hand, or null for none, for a skill that needs one. */
  val shieldArmorType: ArmorType? = null,
) {

  /** The [term] of the tool in hand, at most its [ToolTerm.maxPercent]. */
  fun toolPercent(term: ToolTerm): Int = (toolTerms[term] ?: 0).coerceAtMost(term.maxPercent)

  companion object {

    /** What a promoted prop or a construction site has: attackable, never levelling or learning. */
    val OBJECT_BASELINE: CombatValues = ofBase(
      level = 1,
      base = StatusValues(strength = 1, vitality = 1, intelligence = 1, agility = 1, willpower = 1, dexterity = 1)
    )

    /** A Spell Binding's frozen binder: their attributes and weapon power, wearing and suffering nothing else. */
    fun ofSnapshot(level: Int, attributes: StatusValues, weapon: Weapon): CombatValues {
      return resolve(level, attributes, attributes, weapon, hardDefense = 0, hardMagicDefense = 0)
    }

    /** A structure whose armour is all it has: [OBJECT_BASELINE] with [hardDefense]. */
    fun ofStructure(hardDefense: Int): CombatValues {
      val base = StatusValues(strength = 1, vitality = 1, intelligence = 1, agility = 1, willpower = 1, dexterity = 1)

      return resolve(level = 1, base = base, attributes = base, weapon = Weapon.NONE, hardDefense = hardDefense, hardMagicDefense = 0)
    }

    /**
     * Wearing and suffering nothing: the spawn seed, and an unbuffed mob's value for life. Equals [fromContext] on an
     * empty context, which a test pins so the seed cannot drift from the recalc.
     */
    fun ofBase(level: Int, base: StatusValues, armor: NaturalArmor.Armor = NaturalArmor.Armor.NONE): CombatValues {
      return resolve(level, base, base, Weapon.NONE, hardDefense = armor.defense, hardMagicDefense = armor.magicDefense)
    }

    fun fromContext(level: Int, base: StatusValues, context: StatusValueRecalcContext): CombatValues {
      val resolved = StatusValues(
        strength = context.strength,
        vitality = context.vitality,
        intelligence = context.intelligence,
        agility = context.agility,
        willpower = context.willpower,
        dexterity = context.dexterity
      )

      return resolve(
        level = level,
        base = base,
        attributes = if (resolved == base) base else resolved,
        weapon = Weapon(
          atk = context.attack,
          matk = context.magicAttack,
          upgradeLevel = context.weaponUpgradeLevel,
          ranged = context.rangedWeapon,
          type = context.heldWeaponType,
        ),
        hardDefense = context.hardDefense,
        hardMagicDefense = context.hardMagicDefense,
        hitBonus = context.hit,
        fleeBonus = context.flee,
        critBonus = context.crit,
        elementResistance = context.elementResistance,
        castTimeReduction = context.castTimeReduction,
        elementOverride = context.elementOverride,
        defensePercent = context.defensePercent,
        defenseCutPercent = context.defenseCutPercent,
        hitPercent = context.hitPercent,
        aspdPercent = context.aspdPercent,
        healReceivedPercent = context.healReceivedPercent,
        attackPercent = context.attackPercent,
        magicAttackPercent = context.magicAttackPercent,
        magicDefenseCutPercent = context.magicDefenseCutPercent,
        weaponElement = context.weaponElement
      ).copy(
        damageModifiers = context.damageModifiers,
        cooldownRecoveryPercent = context.cooldownRecoveryPercent,
        expGainPercent = context.expGainPercent,
        potencyFocus = context.potencyFocus,
        staminaCostReduction = context.staminaCostReduction,
        staminaDrainReduction = context.staminaDrainReduction,
        castMovePercent = context.castMovePercent,
        castInterruptResistance = context.castInterruptResistance,
        statusImmunities = context.statusImmunities,
        statusResistance = context.statusResistance,
        swingStatusChance = context.swingStatusChance,
        blockChancePercent = context.blockChancePercent,
        knockbackImmune = context.knockbackImmune,
        immuneToDebuffs = context.immuneToDebuffs,
        armorUnstrippable = context.armorUnstrippable,
        catchChancePoints = context.catchChancePoints,
        leechPermille = context.leechPermille,
        reflexes = context.reflexes,
        essenceCasts = context.essenceCasts,
        essenceAuras = context.essenceAuras,
        unnoticedByWild = context.unnoticedByWild,
        keepsExpOnDeath = context.keepsExpOnDeath,
        bestiaLastStandCooldownSeconds = context.bestiaLastStandCooldownSeconds,
        meleeSplash = context.meleeSplash,
        doomChancePercent = context.doomChancePercent,
        manaCostCutPercent = context.manaCostCutPercent,
        everyNinthSpellFree = context.everyNinthSpellFree,
        meleeReflectPercent = context.meleeReflectPercent,
        firstHitAbsorbSeconds = context.firstHitAbsorbSeconds,
        spellBouncePercent = context.spellBouncePercent,
        untargetableBySpells = context.untargetableBySpells,
        learnedTricks = context.learnedTricks,
        lastStandCooldownSeconds = context.lastStandCooldownSeconds,
        halvesStunAndKnockback = context.halvesStunAndKnockback,
        manaLeechPermille = context.manaLeechPermille,
        spellParryPermille = context.spellParryPermille,
        packBondPercent = context.packBondPercent,
        rejuvenationPermille = context.rejuvenationPermille,
        riftstepCooldownSeconds = context.riftstepCooldownSeconds,
        riftSiphonManaPercent = context.riftSiphonManaPercent,
        carryCapacityPercent = context.carryCapacityPercent,
        arcaneDamagePercent = context.arcaneDamagePercent,
        noticeRangeCutPercent = context.noticeRangeCutPercent,
        offRoadSpeedPercent = context.offRoadSpeedPercent,
        markedPreyDamagePercent = context.markedPreyDamagePercent,
        throwReachTiles = context.throwReachTiles,
        toolTerms = context.toolTerms,
        gearBacklashes = context.gearBacklashes,
        killHealPercent = context.killHealPercent,
        shopSharePercent = context.shopSharePercent,
        glowMetres = context.glowMetres,
        heldWeaponType = context.heldWeaponType,
        heldTool = context.heldTool,
        shieldArmorType = context.shieldArmorType,
        offHandWeapon = offHandWeaponOf(context),
        offHandDamagePercent = context.offHandDamagePercent,
      )
    }

    private fun offHandWeaponOf(context: StatusValueRecalcContext): Weapon? {
      if (context.offHandWeaponType?.isDualWieldable != true) return null

      return Weapon(
        atk = scaled(context.offHandAttack, context.attackPercent),
        matk = 0,
        upgradeLevel = context.offHandUpgradeLevel,
        type = context.offHandWeaponType,
      )
    }

    private fun resolve(
      level: Int,
      base: StatusValues,
      attributes: StatusValues,
      weapon: Weapon,
      hardDefense: Int,
      hardMagicDefense: Int,
      hitBonus: Int = 0,
      fleeBonus: Int = 0,
      critBonus: Int = 0,
      elementResistance: Map<Element, Int> = emptyMap(),
      castTimeReduction: Int = 0,
      elementOverride: Element? = null,
      defensePercent: Int = 0,
      defenseCutPercent: Int = 0,
      hitPercent: Int = 0,
      aspdPercent: Int = 0,
      healReceivedPercent: Int = 0,
      attackPercent: Int = 0,
      magicAttackPercent: Int = 0,
      magicDefenseCutPercent: Int = 0,
      weaponElement: Element? = null
    ): CombatValues {
      val derived = DerivedStatusValues.fromStatusValues(level, attributes, hitBonus, fleeBonus, critBonus)
      val defense = DefenseValues.fromStatusValues(level, attributes, hardDefense, hardMagicDefense)

      return CombatValues(
        base = base,
        attributes = attributes,
        derived = derived.copy(
          hitrate = scaled(derived.hitrate, hitPercent),
          atk = scaled(derived.atk, attackPercent),
          rangedAtk = scaled(derived.rangedAtk, attackPercent),
          matk = scaled(derived.matk, attackPercent + magicAttackPercent)
        ),
        defense = defense
          .let { if (defensePercent == 0) it else it.withHardDefenseRaisedBy(defensePercent) }
          .let { if (defenseCutPercent == 0) it else it.withPhysicalDefenseCutBy(defenseCutPercent) }
          .let { if (magicDefenseCutPercent == 0) it else it.withSoftMagicDefenseCutBy(magicDefenseCutPercent) },
        weapon = when {
          weapon == Weapon.NONE -> Weapon.NONE
          attackPercent == 0 && magicAttackPercent == 0 -> weapon
          else -> weapon.copy(
            atk = scaled(weapon.atk, attackPercent),
            matk = scaled(weapon.matk, attackPercent + magicAttackPercent)
          )
        },
        elementResistance = elementResistance,
        castTimeReduction = castTimeReduction,
        elementOverride = elementOverride,
        aspdPercent = aspdPercent,
        healReceivedPercent = healReceivedPercent,
        weaponElement = weaponElement
      )
    }

    private fun scaled(value: Int, percent: Int): Int {
      return (value * (100 + percent) / 100).coerceAtLeast(0)
    }
  }
}
