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
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.master.skill.SkillListSMSG
import net.bestia.zone.mocks.GameClientMock
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.rift.RiftBulwark
import net.bestia.zone.worldevent.rift.RiftGate
import net.bestia.zone.worldevent.rift.Rifts
import net.bestia.zone.worldevent.rift.SealStones
import net.bestia.zone.faction.temple.Temple
import net.bestia.zone.faction.temple.TempleRegistry
import net.bestia.zone.world.mana.ManaField
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.repository.findByIdOrNull
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A sworn master casts its Order's rite at a rift gate - most with a ritual's charge - or at the seal stone a rift
 * left. A rite that is a deed credits the Order and the master's rank.
 */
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
  private lateinit var sealStones: SealStones

  @Autowired
  private lateinit var worldService: WorldService

  @Autowired
  private lateinit var residency: WorldObjectResidencyService

  @Autowired
  private lateinit var provinces: ProvinceService

  @Autowired
  private lateinit var temples: TempleRegistry

  @Autowired
  private lateinit var items: ItemTemplateRegistry

  @Autowired
  private lateinit var world: WorldView

  @Autowired
  private lateinit var manaField: ManaField

  private val openedRifts = mutableListOf<StoredRift>()
  private val gates = mutableListOf<EntityId>()
  private val levelsBefore = mutableMapOf<EntityId, Int>()
  private val raisedStones = mutableListOf<Vec3L>()
  private val citadels = mutableListOf<Temple>()

  /**
   * Every test opens its rift where its master stands, and both masters stand in the same town. A rift left open would
   * swallow the next test's on the rift tick (the older of two touching rifts merges the younger), and a rite cast at
   * the swallowed one's gate does nothing.
   */
  @AfterEach
  fun endRifts() {
    synchronized(manaField) { openedRifts.forEach { it.phase = StoredRift.Phase.DISSOLVED } }
  }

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
    world.read { citadels.forEach(temples::remove) }
    world.post { sealStones.all().filter { Vec3L(it.x, it.y, it.z) in raisedStones }.forEach(sealStones::remove) }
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

  @Test
  fun `a Chaos master of rank 4 unbinds a seal stone`() {
    raiseCitadel(Faction.CHAOS, 9_001L)
    val breaker = swear(clientPlayer1, testData.account1.masterIds.first(), "chaos", SkillId.FACTION_UNBIND, rankPoints = 600)
    val at = world.modify(breaker) { id -> get(id, Position::class)!!.toVec3L() }!! + Vec3L(2, 0, 0)
    world.modify(breaker) { residency.placeNow(this, sealStones.raise(at, 500.0, bestiaClock.now().absoluteSecond)) }
    raisedStones += at
    raiseToSwearLevel(breaker)
    world.modify(breaker) { id -> get(id, Mana::class)!!.apply { current = max } }
    carry(clientPlayer1, breaker, "sigil_shard")

    clientPlayer1.sendMessage(ActivateSkillCMSG(clientPlayer1.connectedPlayerId, skillIds[SkillId.FACTION_UNBIND]!!, 1, at, 0L))

    await { assertTrue(sealStones.all().none { Vec3L(it.x, it.y, it.z) == at }, "the stone still stands") }
    awaitCredit(breaker, FactionDeed.STORE_BROKEN, provinceOf(at), Faction.CHAOS, points = 5, rankPoints = 605)
  }

  @Test
  fun `an Eternity master of rank 4 holds a seal window open longer`() {
    raiseCitadel(Faction.ETERNITY, 9_002L)
    val holder = swear(clientPlayer2, testData.account2.masterIds.first(), "eternity", SkillId.FACTION_BULWARK, rankPoints = 600)
    val at = world.modify(holder) { id -> get(id, Position::class)!!.toVec3L() }!!
    val (rift, gate) = openRiftAt(at, province = 8)
    val windowEnds = bestiaClock.now().absoluteSecond + FAR_AHEAD
    // In one lease: a rift tick between the two would find the window open with nothing holding it, and seal it.
    world.modify(gate) { id ->
      rift.sealWindowEndsAtSecond = windowEnds
      statusEffects.applyEffect(this, id, StatusEffectId.RIFT_SEAL_WINDOW, 1, potency = 100)
    }
    raiseToSwearLevel(holder)
    world.modify(holder) { id -> get(id, Mana::class)!!.apply { current = max } }
    carry(clientPlayer2, holder, "sigil_shard")

    clientPlayer2.sendMessage(ActivateSkillCMSG(clientPlayer2.connectedPlayerId, skillIds[SkillId.FACTION_BULWARK]!!, 1, at, gate))

    await { assertTrue(rift.sealWindowEndsAtSecond > windowEnds, "the window did not grow") }
    await { assertEquals(true, world.modify(gate) { id -> has(id, RiftBulwark::class) }) }
  }

  /**
   * Swears the client's master to [order] at [rankPoints] and waits until its rank skill [rite] shows in its skill
   * list. Leaves any Order first, since the tests share their masters and run in any order.
   */
  private fun swear(client: GameClientMock, masterId: Long, order: String, rite: SkillId, rankPoints: Long = 0): EntityId {
    client.connect(masterId)
    await { connectionInfoService.getSelectedMasterEntityId(client.connectedPlayerId) }
    command(client, "/faction leave")
    command(client, "/faction swear $order")
    await {
      val answer = client.tryGetLastReceived(ChatSMSG::class)?.text.orEmpty()
      assert(answer.startsWith("Sworn to the Order")) { "unexpected answer: $answer" }
    }
    if (rankPoints > 0) {
      command(client, "/faction points $rankPoints")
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
    carry(client, caster, "rift_salt")
    client.sendMessage(ActivateSkillCMSG(client.connectedPlayerId, skillIds[rite]!!, 1, at, gate))

    return rift to gate
  }

  private fun awaitCredit(master: EntityId, deed: FactionDeed, province: Int, faction: Faction, points: Long, rankPoints: Long = points) {
    await {
      val membership = world.modify(master) { id -> get(id, FactionMembership::class) }
      assertEquals(rankPoints, membership?.rankPoints)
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
    // The rift tick steps rifts under the field's lock. A knot it saw before it is opened here dissolves in a calm town.
    val rift = synchronized(manaField) {
      rifts.formKnot(at.x.toDouble(), at.y.toDouble(), province, now, opensAt = now).apply {
        phase = StoredRift.Phase.OPEN
        stage = 1
        reservoir = 1_000.0
        collapsesAtSecond = now + FAR_AHEAD
        nextWaveAtSecond = now + FAR_AHEAD
      }
    }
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

  /** The rank-4 skills need the Order's citadel standing. Only its record: no entity is needed for that. */
  private fun raiseCitadel(faction: Faction, siteStructureId: Long) {
    val citadel = Temple(siteStructureId, faction, 0, Vec3L(0, 0, 0), 0L, Instant.EPOCH, Instant.EPOCH, standing = true, citadel = true)
    citadels += citadel
    world.read { temples.put(citadel) }
  }

  private fun provinceOf(at: Vec3L): Int {
    val voxel = worldService.config.voxelSize

    return provinces.provinceAt(at.x * voxel, at.y * voxel)!!.index
  }

  /** The reagent [identifier] in the caster's bag, which the Order's rites use up. */
  private fun carry(client: GameClientMock, caster: EntityId, identifier: String) {
    val itemId = items.idOf(identifier)!!
    command(client, "/item $identifier 1")
    await { assertEquals(true, world.modify(caster) { id -> get(id, Inventory::class)?.hasItem(itemId.toInt()) }) }
  }

  private fun command(client: GameClientMock, text: String) {
    client.sendMessage(ChatCMSG(playerId = client.connectedPlayerId, type = ChatType.COMMAND, text = text))
  }

  private companion object {
    const val FAR_AHEAD = 1_000_000L
    const val SWEAR_LEVEL = 40
  }
}
