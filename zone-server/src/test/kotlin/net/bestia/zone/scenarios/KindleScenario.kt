package net.bestia.zone.scenarios

import net.bestia.worldgen.core.Faction
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.battle.StatusEffectService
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

/** A master sworn to Chaos holds Kindle and feeds a rift with it, which credits Chaos and the master's rank. */
class KindleScenario : BestiaNoSocketScenario(autoClientConnect = false) {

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

  private var rift: StoredRift? = null
  private var gate: EntityId? = null
  private var levelBefore: Int? = null

  private val masterId: Long
    get() {
      return testData.account1.masterIds.first()
    }

  @AfterAll
  fun cleanUp() {
    // The Spring context is shared with every other scenario: no master may stay sworn, and no rift may stay open.
    runCatching { command("/faction leave") }
    levelBefore?.let { before ->
      runCatching { world.modify(connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId)) { id -> add(id, Level(before)) } }
    }
    masterRepository.findByIdOrNull(masterId)?.let {
      it.faction = null
      it.factionSwornAt = null
      it.unswornUntil = null
      it.factionRankPoints = 0
      masterRepository.save(it)
    }
    tallies.deleteAll()
    gate?.let { id -> world.modify(id) { destroy(it) } }
    rift?.let {
      it.phase = StoredRift.Phase.DISSOLVED
      rifts.saveAll(listOf(it))
    }
  }

  @Test
  fun `a Chaos master kindles a rift with a ritual's charge`() {
    clientPlayer1.connect(masterId)
    await { connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId) }
    val kindler = connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId)
    val kindle = skillIds[SkillId.FACTION_KINDLE]!!

    command("/faction swear chaos")
    await {
      val answer = clientPlayer1.tryGetLastReceived(ChatSMSG::class)?.text.orEmpty()
      assert(answer.startsWith("Sworn to the Order of Chaos")) { "unexpected answer: $answer" }
    }
    await {
      val skills = clientPlayer1.getLastReceived(SkillListSMSG::class).skills
      assertTrue(skills.any { it.skillId == kindle && it.fromOrder }, "Kindle is not in the list: $skills")
    }

    val at = world.modify(kindler) { id -> get(id, Position::class)!!.toVec3L() }!!
    val openRift = openRiftAt(at)
    raiseToSwearLevel(kindler)
    world.modify(kindler) { id ->
      get(id, Mana::class)!!.apply { current = max }
      statusEffects.applyEffect(this, id, StatusEffectId.RITUAL_CHARGE, 1, amount = 10)
    }
    clientPlayer1.sendMessage(ActivateSkillCMSG(clientPlayer1.connectedPlayerId, kindle, 1, at, gate!!))

    await { assertEquals(1, openRift.kindles) }
    await {
      val membership = world.modify(kindler) { id -> get(id, FactionMembership::class) }
      assertEquals(4, membership?.rankPoints)
    }
    await {
      val tally = tallies.findByDeedAndProvinceIndexAndWeek(FactionDeed.RIFT_KINDLED, PROVINCE, weeks.current())
      assertEquals(Faction.CHAOS to 4L, tally?.let { it.faction to it.points })
    }
  }

  /** A sworn master is level 40 or more, which is what pays Kindle's mana. The recount sets the new mana. */
  private fun raiseToSwearLevel(master: EntityId) {
    world.modify(master) { id ->
      val level = get(id, Level::class)!!
      levelBefore = level.level
      repeat(SWEAR_LEVEL - level.level) { level.inc() }
      add(id, IsStatusValueDirty)
    }
    await { assertEquals(false, world.modify(master) { id -> has(id, IsStatusValueDirty::class) }) }
  }

  /** An open rift that stays young and quiet through the test, with its gate two steps from [at]. */
  private fun openRiftAt(at: Vec3L): StoredRift {
    val now = bestiaClock.now().absoluteSecond
    val formed = rifts.formKnot(at.x.toDouble(), at.y.toDouble(), PROVINCE, now, opensAt = now)
    formed.phase = StoredRift.Phase.OPEN
    formed.stage = 1
    formed.reservoir = 1_000.0
    formed.collapsesAtSecond = now + FAR_AHEAD
    formed.nextWaveAtSecond = now + FAR_AHEAD
    rift = formed

    gate = world.createEntity { id ->
      add(id, Position.fromVec3(at + Vec3L(2, 0, 0)))
      add(id, RiftGate(formed.id))
      add(id, CombatStats(CombatValues.ofStructure(100)))
      add(id, Health(1_000_000, 1_000_000))
    }
    return formed
  }

  private fun command(text: String) {
    clientPlayer1.sendMessage(ChatCMSG(playerId = clientPlayer1.connectedPlayerId, type = ChatType.COMMAND, text = text))
  }

  private companion object {
    const val PROVINCE = 6
    const val FAR_AHEAD = 1_000_000L
    const val SWEAR_LEVEL = 40
  }
}
