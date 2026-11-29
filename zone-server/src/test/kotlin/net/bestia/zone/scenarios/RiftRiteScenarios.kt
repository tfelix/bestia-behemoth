package net.bestia.zone.scenarios

import net.bestia.worldgen.core.Faction
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.net.ActivateSkillCMSG
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.chat.net.ChatCMSG
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.master.skill.SkillListSMSG
import net.bestia.zone.mocks.GameClientMock
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.rift.RiftGate
import net.bestia.zone.worldevent.rift.Rifts
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.repository.findByIdOrNull
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A sworn master casts its Order's rite at a rift gate with a ritual's charge, which credits the Order and its rank. */
class RiftRiteScenarios : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var masterRepository: MasterRepository

  @Autowired
  private lateinit var tallies: DeedTallyRepository

  @Autowired
  private lateinit var weeks: CovenantWeeks

  @Autowired
  private lateinit var rifts: Rifts

  @Autowired
  private lateinit var bestiaClock: BestiaClock

  @Autowired
  private lateinit var skillIds: SkillIds

  @Autowired
  private lateinit var statusEffects: StatusEffectService

  @Autowired
  private lateinit var world: WorldView

  private val openedRifts = mutableListOf<StoredRift>()
  private val gates = mutableListOf<EntityId>()
  private val levelsBefore = mutableMapOf<EntityId, Int>()

  @AfterAll
  fun cleanUp() {
    // The Spring context is shared with every other scenario: no master may stay sworn, and no rift may stay open.
    listOf(clientPlayer1, clientPlayer2).forEach { client -> runCatching { command(client, "/faction leave") } }
    levelsBefore.forEach { (master, before) -> runCatching { world.modify(master) { id -> add(id, Level(before)) } } }
    listOf(testData.account1, testData.account2).mapNotNull { masterRepository.findByIdOrNull(it.masterIds.first()) }.forEach {
      it.faction = null
      it.factionSwornAt = null
      it.unswornUntil = null
      it.factionRankPoints = 0
      masterRepository.save(it)
    }
    tallies.deleteAll()
    gates.forEach { gate -> world.modify(gate) { destroy(it) } }
    openedRifts.forEach { it.phase = StoredRift.Phase.DISSOLVED }
    rifts.saveAll(openedRifts)
  }

  @Test
  fun `a Chaos master kindles a rift`() {
    val kindler = swear(clientPlayer1, testData.account1.masterIds.first(), "chaos", SkillId.FACTION_KINDLE)
    val (rift, _) = castAtNewRift(clientPlayer1, kindler, SkillId.FACTION_KINDLE, province = 6)

    await { assertEquals(1, rift.kindles) }
    awaitCredit(kindler, FactionDeed.RIFT_KINDLED, province = 6, Faction.CHAOS, points = 4)
  }

  @Test
  fun `a Circle master tempers a rift`() {
    val temperer = swear(clientPlayer2, testData.account2.masterIds.first(), "circle", SkillId.FACTION_TEMPER)
    val (rift, gate) = castAtNewRift(clientPlayer2, temperer, SkillId.FACTION_TEMPER, province = 7)

    await { assertTrue(rift.isTempered(bestiaClock.now().absoluteSecond)) }
    await {
      val holds = world.modify(gate) { id -> get(id, StatusEffects::class)?.hasEffect(StatusEffectId.RIFT_TEMPERED.id) }
      assertEquals(true, holds)
    }
    awaitCredit(temperer, FactionDeed.RIFT_TEMPERED, province = 7, Faction.CIRCLE, points = 3)
  }

  /** Swears the client's master to [order] and waits until its rite [rite] shows in its skill list. */
  private fun swear(client: GameClientMock, masterId: Long, order: String, rite: SkillId): EntityId {
    client.connect(masterId)
    await { connectionInfoService.getSelectedMasterEntityId(client.connectedPlayerId) }
    command(client, "/faction swear $order")
    await {
      val answer = client.tryGetLastReceived(ChatSMSG::class)?.text.orEmpty()
      assert(answer.startsWith("Sworn to the Order")) { "unexpected answer: $answer" }
    }
    val skillId = skillIds[rite]!!
    await {
      val skills = client.getLastReceived(SkillListSMSG::class).skills
      assertTrue(skills.any { it.skillId == skillId && it.fromOrder }, "$rite is not in the list: $skills")
    }

    return connectionInfoService.getSelectedMasterEntityId(client.connectedPlayerId)
  }

  private fun castAtNewRift(client: GameClientMock, caster: EntityId, rite: SkillId, province: Int): Pair<StoredRift, EntityId> {
    val at = world.modify(caster) { id -> get(id, Position::class)!!.toVec3L() }!!
    val (rift, gate) = openRiftAt(at, province)
    raiseToSwearLevel(caster)
    world.modify(caster) { id ->
      get(id, Mana::class)!!.apply { current = max }
      statusEffects.applyEffect(this, id, StatusEffectId.RITUAL_CHARGE, 1, amount = 10)
    }
    client.sendMessage(ActivateSkillCMSG(client.connectedPlayerId, skillIds[rite]!!, 1, at, gate))

    return rift to gate
  }

  private fun awaitCredit(master: EntityId, deed: FactionDeed, province: Int, faction: Faction, points: Long) {
    await {
      val membership = world.modify(master) { id -> get(id, FactionMembership::class) }
      assertEquals(points, membership?.rankPoints)
    }
    await {
      val tally = tallies.findByDeedAndProvinceIndexAndWeek(deed, province, weeks.current())
      assertEquals(faction to points, tally?.let { it.faction to it.points })
    }
  }

  /** A sworn master is level 40 or more, which is what pays a rite's mana. The recount sets the new mana. */
  private fun raiseToSwearLevel(master: EntityId) {
    world.modify(master) { id ->
      val level = get(id, Level::class)!!
      levelsBefore[master] = level.level
      repeat(SWEAR_LEVEL - level.level) { level.inc() }
      add(id, IsStatusValueDirty)
    }
    await { assertEquals(false, world.modify(master) { id -> has(id, IsStatusValueDirty::class) }) }
  }

  /** An open rift that stays young and quiet through the test, with its gate two steps from [at]. */
  private fun openRiftAt(at: Vec3L, province: Int): Pair<StoredRift, EntityId> {
    val now = bestiaClock.now().absoluteSecond
    val rift = rifts.formKnot(at.x.toDouble(), at.y.toDouble(), province, now, opensAt = now)
    rift.phase = StoredRift.Phase.OPEN
    rift.stage = 1
    rift.reservoir = 1_000.0
    rift.collapsesAtSecond = now + FAR_AHEAD
    rift.nextWaveAtSecond = now + FAR_AHEAD
    openedRifts += rift

    val gate = world.createEntity { id ->
      add(id, Position.fromVec3(at + Vec3L(2, 0, 0)))
      add(id, RiftGate(rift.id))
      add(id, CombatStats(CombatValues.ofStructure(100)))
      add(id, Health(1_000_000, 1_000_000))
    }
    gates += gate
    return rift to gate
  }

  private fun command(client: GameClientMock, text: String) {
    client.sendMessage(ChatCMSG(playerId = client.connectedPlayerId, type = ChatType.COMMAND, text = text))
  }

  private companion object {
    const val FAR_AHEAD = 1_000_000L
    const val SWEAR_LEVEL = 40
  }
}
