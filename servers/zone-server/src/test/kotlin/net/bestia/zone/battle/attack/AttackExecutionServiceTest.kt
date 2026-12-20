package net.bestia.zone.battle.attack

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.BattleContextFactory
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.ecs.attack.AttackDelay
import net.bestia.zone.battle.BattleContextFixture
import net.bestia.zone.battle.Weapon
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import net.bestia.zone.battle.FixedRandom
import net.bestia.zone.prop.PropPromotionService
import java.util.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import net.bestia.zone.battle.ecs.damage.IncomingDamage
import net.bestia.zone.battle.damage.ownByPlayer
import net.bestia.zone.battle.damage.wardPlayer
import net.bestia.zone.battle.damage.ShieldGuard
import net.bestia.zone.battle.damage.DamageEntitySMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.skillIdsOf
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OperationErrorSMSG
class AttackExecutionServiceTest {

  private val world = testWorld()

  /**
   * Always draws zero, so `nextFloat()` is 0.0: below every hit and crit threshold, and no attack variance. The
   * point of these tests is the pathway, and with the fixture's identical stats a real roll misses about one
   * swing in five.
   */
  private val alwaysLands = FixedRandom(0f)

  private fun serviceWith(random: Random) = AttackExecutionService(
    BattleContextFactory(PropPromotionService(mockk(relaxed = true))),
    AttackStrategyFactory(LineOfSightService(), random),
    mockk(relaxed = true),
    BasicAttackResolver(mockk(relaxed = true)),
    mockk(relaxed = true)
  )

  private val sut = serviceWith(alwaysLands)

  @Test
  fun `a swing between players under a ward is refused and costs no delay`() {
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0)).also { world.wardPlayer(it) }
    val target = world.spawnFighter(at = Vec3L(1, 0, 0)).also { world.ownByPlayer(it) }

    assertEquals(AttackOutcome.REFUSED, sut.attack(world, attacker, target, BattleAttack.getBasicMeleeAttack()))
    assertFalse(world.has(attacker, AttackDelay::class), "a refused swing armed the attack delay")
    assertFalse(world.has(target, IncomingDamage::class))
  }

  @Test
  fun `a swing in reach stages damage on the target`() {
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))

    sut.attack(world, attacker, target, BattleAttack.getBasicMeleeAttack())

    // What the old arrangement could not do at all: a mob cast skill id 0, a row `skills.yml` never had.
    assertTrue(world.has(target, IncomingDamage::class), "a swing in reach must resolve onto the target")
  }

  @Test
  fun `a basic swing takes real health off`() {
    // Both fighters have every attribute at 10 and no Level component, so BattleContextFactory reads level 1:
    // ATK = 1/4 + 10 + (10/10)² + 10/5 + 10/3 = 16, and `alwaysLands` also wins the crit roll, so the swing bypasses
    // the target's soft defence for floor(2 * 16 * 1.4) = 44.
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))

    sut.attack(world, attacker, target, BattleAttack.getBasicMeleeAttack())

    assertEquals(44, world.get(target, IncomingDamage::class)?.total())
  }

  @Test
  fun `an ordinary hit is smaller than a critical, and pays the target's defence`() {
    // 0.5 clears the hit check (about 0.84 for these two) but not the crit check (about 0.024), and spends half
    // the variance: floor(2 * 16 * 0.925) - 10/2 = 29 - 5 = 24.
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))

    serviceWith(FixedRandom(0.5f)).attack(world, attacker, target, BattleAttack.getBasicMeleeAttack())

    assertEquals(24, world.get(target, IncomingDamage::class)?.total())
  }

  @Test
  fun `a hidden target is struck only by the hunter who marked it`() {
    val hunter = world.spawnFighter(at = Vec3L(0, 0, 0))
    val other = world.spawnFighter(at = Vec3L(0, 1, 0))
    val prey = world.spawnFighter(at = Vec3L(1, 0, 0))
    world.add(prey, StatusEffects(mutableListOf(
      ActiveStatusEffect(StatusEffectId.HIDING.id, level = 1, remainingSeconds = 60f),
      ActiveStatusEffect(StatusEffectId.HUNTERS_MARK.id, level = 1, remainingSeconds = 30f, sourceEntityId = hunter),
    )))

    assertEquals(AttackOutcome.IMPOSSIBLE, sut.attack(world, other, prey, BattleAttack.getBasicMeleeAttack()))
    assertEquals(AttackOutcome.SWUNG, sut.attack(world, hunter, prey, BattleAttack.getBasicMeleeAttack()))
  }

  @Test
  fun `a target out of the weapon's reach is not touched`() {
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(30, 0, 0))

    sut.attack(world, attacker, target, BattleAttack.getBasicMeleeAttack())

    assertFalse(world.has(target, IncomingDamage::class), "a basic swing reaches one tile")
  }

  @Test
  fun `a ranged default attack reaches six tiles and no further`() {
    val shooter = world.spawnFighter(at = Vec3L(0, 0, 0))
    val inReach = world.spawnFighter(at = Vec3L(6, 0, 0))
    val tooFar = world.spawnFighter(at = Vec3L(7, 0, 0))
    val shot = BattleAttack.getBasicRangedAttack()

    assertEquals(AttackOutcome.OUT_OF_RANGE, sut.attack(world, shooter, tooFar, shot))
    assertEquals(AttackOutcome.SWUNG, sut.attack(world, shooter, inReach, shot))
    assertTrue(world.has(inReach, IncomingDamage::class))
  }

  @Test
  fun `an attacker with no status values cannot fight, and is refused rather than throwing`() {
    // What a prop or a freshly created entity looks like: BattleContextFactory returns null for it.
    val attacker = world.createEntity { id -> world.add(id, Position.fromVec3(Vec3L(0, 0, 0))) }
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))

    sut.attack(world, attacker, target, BattleAttack.getBasicMeleeAttack())

    assertFalse(world.has(target, IncomingDamage::class))
  }

  @Test
  fun `two swings on the same target add up rather than replacing each other`() {
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))
    val swing = BattleAttack.getBasicMeleeAttack(Element.NORMAL)

    sut.attack(world, attacker, target, swing)
    world.readyToSwing(attacker)
    sut.attack(world, attacker, target, swing)

    assertEquals(
      2,
      world.get(target, IncomingDamage::class)?.amounts?.size,
      "each swing is its own entry on the target's IncomingDamage component, so neither is lost"
    )
  }

  @Test
  fun `a second swing before the attack delay has elapsed is refused`() {
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))
    val swing = BattleAttack.getBasicMeleeAttack()

    assertEquals(AttackOutcome.SWUNG, sut.attack(world, attacker, target, swing))

    assertEquals(
      AttackOutcome.NOT_READY,
      sut.attack(world, attacker, target, swing),
      "asking again cannot make an entity swing faster than its attack speed"
    )
    assertEquals(
      1,
      world.get(target, IncomingDamage::class)?.amounts?.size,
      "and the refused swing must stage nothing"
    )
  }

  @Test
  fun `a swing out of reach costs no attack delay`() {
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0))
    val far = world.spawnFighter(at = Vec3L(30, 0, 0))
    val near = world.spawnFighter(at = Vec3L(1, 0, 0))
    val swing = BattleAttack.getBasicMeleeAttack()

    assertEquals(AttackOutcome.OUT_OF_RANGE, sut.attack(world, attacker, far, swing))

    assertEquals(
      AttackOutcome.SWUNG,
      sut.attack(world, attacker, near, swing),
      "a swing that never happened must not put the attacker on its attack delay"
    )
  }

  @Test
  fun `the attack delay armed is the one the attacker's own agility and dexterity earn`() {
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))

    sut.attack(world, attacker, target, BattleAttack.getBasicMeleeAttack())

    // Every attribute at 10: 700ms motion less (4*10 + 10)/1000 of it, doubled.
    assertEquals(1.33f, world.get(attacker, AttackDelay::class)?.remainingSeconds)
  }

  /** Clears whatever the last swing cost, so a test can take the next one without ticking a world. */
  private fun World.readyToSwing(entityId: EntityId) {
    getOrThrow(entityId, AttackDelay::class).remainingSeconds = 0f
  }

  @Test
  fun `a missed swing stages nothing`() {
    val neverLands = FixedRandom(1f)
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))

    serviceWith(neverLands).attack(world, attacker, target, BattleAttack.getBasicMeleeAttack())

    assertFalse(
      world.has(target, IncomingDamage::class),
      "a miss is broadcast for the client to show, but must not stage a hit"
    )
  }

  @Test
  fun `a swing the target's shield catches stages nothing`() {
    val attacker = world.spawnFighter(at = Vec3L(0, 0, 0))
    val knight = world.spawnFighter(at = Vec3L(1, 0, 0))
    world.getOrThrow(knight, CombatStats::class).apply { values = values.copy(blockChancePercent = 100) }
    val guarded = AttackExecutionService(
      BattleContextFactory(PropPromotionService(mockk(relaxed = true))),
      AttackStrategyFactory(LineOfSightService(), alwaysLands),
      mockk(relaxed = true),
      BasicAttackResolver(mockk(relaxed = true)),
      mockk(relaxed = true),
      shieldGuard = ShieldGuard(alwaysLands),
    )

    guarded.attack(world, attacker, knight, BattleAttack.getBasicMeleeAttack())

    assertFalse(world.has(knight, IncomingDamage::class))
  }

  @Test
  fun `a dual wielder's second weapon strikes after the main hand, at Dual Wield's share`() {
    val duelist = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))
    world.getOrThrow(duelist, CombatStats::class).apply {
      values = values.copy(offHandWeapon = Weapon(atk = 0, matk = 0, upgradeLevel = 0), offHandDamagePercent = 50)
    }

    sut.attack(world, duelist, target, BattleAttack.getBasicMeleeAttack())

    // The main hand as in the swing above, 44; the second weapon at half of it, 22.
    assertEquals(listOf(44, 22), world.get(target, IncomingDamage::class)?.amounts?.map { it.amount })
  }

  @Test
  fun `a second weapon does not swing without Dual Wield`() {
    val holder = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))
    world.getOrThrow(holder, CombatStats::class).apply {
      values = values.copy(offHandWeapon = Weapon(atk = 30, matk = 0, upgradeLevel = 0), offHandDamagePercent = 0)
    }

    sut.attack(world, holder, target, BattleAttack.getBasicMeleeAttack())

    assertEquals(1, world.get(target, IncomingDamage::class)?.amounts?.size)
  }

  @Test
  fun `a Triple Blow lands the swing twice over, shown as three blows`() {
    val brawler = world.spawnFighter(at = Vec3L(0, 0, 0)).also { world.add(it, KnownSkills(mutableMapOf(TRIPLE_BLOW_ID to 10))) }
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))
    val messages = mockk<OutMessageProcessor>(relaxed = true)

    brawlerService(messages).attack(world, brawler, target, BattleAttack.getBasicMeleeAttack())

    // The swing above, 44, at 200%.
    assertEquals(listOf(88), world.get(target, IncomingDamage::class)?.amounts?.map { it.amount })
    verify { messages.sendToObserversOf(world, target, match<DamageEntitySMSG> { it.div == 3 && it.damage == 88 }) }
  }

  @Test
  fun `a Triple Blow comes from the main hand only`() {
    val brawler = world.spawnFighter(at = Vec3L(0, 0, 0)).also { world.add(it, KnownSkills(mutableMapOf(TRIPLE_BLOW_ID to 10))) }
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))
    world.getOrThrow(brawler, CombatStats::class).apply {
      values = values.copy(offHandWeapon = Weapon(atk = 0, matk = 0, upgradeLevel = 0), offHandDamagePercent = 50)
    }

    brawlerService().attack(world, brawler, target, BattleAttack.getBasicMeleeAttack())

    assertEquals(listOf(88, 22), world.get(target, IncomingDamage::class)?.amounts?.map { it.amount })
  }

  @Test
  fun `without Triple Blow a swing stays one blow`() {
    val fighter = world.spawnFighter(at = Vec3L(0, 0, 0))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))

    brawlerService().attack(world, fighter, target, BattleAttack.getBasicMeleeAttack())

    assertEquals(listOf(44), world.get(target, IncomingDamage::class)?.amounts?.map { it.amount })
  }

  @Test
  fun `a tree without an axe in hand is refused before the swing and the player is told`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val service = AttackExecutionService(
      BattleContextFactory(PropPromotionService(mockk(relaxed = true))),
      AttackStrategyFactory(LineOfSightService(), alwaysLands),
      messages,
      BasicAttackResolver(mockk(relaxed = true)),
      mockk(relaxed = true),
      felling = Felling(skillIdsOf()),
    )
    val feller = world.spawnFighter(at = Vec3L(0, 0, 0)).also { world.add(it, Account(ACCOUNT_ID)) }
    val tree = world.spawnFighter(at = Vec3L(1, 0, 0))
      .also { world.add(it, StaticVisual(StaticEntityKind.TREE, variant = 0, heightDm = 60)) }

    assertEquals(AttackOutcome.CANNOT_FELL, service.attack(world, feller, tree, BattleAttack.getBasicMeleeAttack()))
    assertFalse(world.has(feller, AttackDelay::class), "a swing that never happened armed the attack delay")
    assertFalse(world.has(tree, IncomingDamage::class))
    verify(exactly = 1) { messages.sendToPlayer(ACCOUNT_ID, OperationErrorSMSG(OpError.FELLING_NEEDS_AXE)) }
  }

  /** Every roll comes up, so Triple Blow always strikes for whoever knows it. */
  private fun brawlerService(messages: OutMessageProcessor = mockk(relaxed = true)): AttackExecutionService {
    val skillIds = skillIdsOf(SkillId.M_TRIPLE_BLOW to TRIPLE_BLOW_ID)

    return AttackExecutionService(
      BattleContextFactory(PropPromotionService(mockk(relaxed = true))),
      AttackStrategyFactory(LineOfSightService(), alwaysLands),
      messages,
      BasicAttackResolver(mockk(relaxed = true)),
      mockk(relaxed = true),
      tripleBlow = TripleBlow(skillIds, alwaysLands),
    )
  }

  private fun World.spawnFighter(at: Vec3L): EntityId = createEntity { id ->
    add(id, Position.fromVec3(at))
    add(id, BattleContextFixture.combatStats())
  }

  private companion object {
    const val TRIPLE_BLOW_ID = 144L
    const val ACCOUNT_ID = 3L
  }
}
