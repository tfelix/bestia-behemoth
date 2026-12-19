package net.bestia.zone.scenarios

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.account.AccountFactory
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.casting.net.ActivateSkillCMSG
import net.bestia.zone.control.net.InteractEntityCMSG
import net.bestia.zone.crafting.station.MiningShaftSMSG
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.GroundItemStack
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.mining.OreInBrush
import net.bestia.zone.item.mining.PickaxeMining
import net.bestia.zone.item.mining.RoughGemScript
import net.bestia.zone.item.mining.ShaftOre
import net.bestia.zone.item.mining.ecs.MiningSwing
import net.bestia.zone.item.net.EquipItemCMSG
import net.bestia.zone.item.net.UseItemCMSG
import net.bestia.zone.master.MasterFactory
import net.bestia.zone.master.net.GetSkillsCMSG
import net.bestia.zone.master.skill.SkillListSMSG
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.mocks.GameClientMock
import net.bestia.zone.mocks.GameClientMockFactory
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.treasure.net.DigCMSG
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.MasterSpawnPointService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.awt.Color
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** A Miner works real ore in the test world with the Miner's skills: pickaxe, Rich Veins, Blasting, Gem Lore, Sonar. */
class MiningScenarios : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var accountFactory: AccountFactory

  @Autowired
  private lateinit var masterFactory: MasterFactory

  @Autowired
  private lateinit var masterSpawnPointService: MasterSpawnPointService

  @Autowired
  private lateinit var gameClientFactory: GameClientMockFactory

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var world: WorldView

  @Autowired
  private lateinit var skills: SkillRepository

  @Autowired
  private lateinit var inventoryService: InventoryService

  @Autowired
  private lateinit var items: ItemTemplateRegistry

  @Autowired
  private lateinit var oreSpots: OreSpots

  @Autowired
  private lateinit var oreInBrush: OreInBrush

  @Autowired
  private lateinit var structures: PlayerStructureRegistry

  private lateinit var client: GameClientMock

  private val accountId get() = client.connectedPlayerId

  @BeforeAll
  fun createMiner() {
    val account = accountFactory.createAccount(LOGIN_ACCOUNT_ID)
    val masterId = masterFactory.create(
      account.id,
      MasterFactory.CreateMasterData(
        name = "prospector",
        hairColor = Color.WHITE,
        skinColor = Color.WHITE,
        hair = Hairstyle.HAIR_1,
        face = Face.FACE_1,
        body = BodyType.BODY_M_1,
        spawnPointId = masterSpawnPointService.ensureComputed().first().id.toInt(),
        slot = 0,
      )
    ).id
    inventoryService.addItem(masterId, PICKAXE, 1)

    client = gameClientFactory.getGameClient(accountId = account.id)
    client.connect(masterId)
  }

  @AfterAll
  fun leave() {
    client.disconnect()
  }

  @Test
  @Order(1)
  fun `the Miner takes a pickaxe in hand`() {
    world.modify(miner()) { id ->
      repeat(MINER_LEVEL - 1) { get(id, Level::class)!!.inc() }
      add(id, IsStatusValueDirty)
    }

    client.sendMessage(EquipItemCMSG(accountId, pickaxe(), EquipmentSlot.RIGHT_HAND))

    await { assertNotNull(world.read { get(miner(), Equipment::class)?.get(EquipmentSlot.RIGHT_HAND) }) }
  }

  @Test
  @Order(2)
  fun `an untrained miner is refused ore above level 10, and it stays in the rock`() {
    val ore = hardOre()
    standNextTo(ore)
    client.clearMessages()

    client.sendMessage(DigCMSG(accountId, ore + ABOVE))

    val refusal = awaitValue { assertNotNull(client.tryGetLastReceived(OperationErrorSMSG::class)) }
    assertEquals(OpError.MINE_ORE_TOO_HARD, refusal.code)
    assertNull(world.read { get(miner(), MiningSwing::class) })
  }

  @Test
  @Order(3)
  fun `a trained miner breaks the rock and the ore goes into the bag`() {
    learn("M_MINING", 5)
    val ore = hardOre()
    val itemId = oreSpots.itemAt(ore)
    standNextTo(ore)

    client.sendMessage(DigCMSG(accountId, ore + ABOVE))
    val swing = awaitValue { assertNotNull(world.read { get(miner(), MiningSwing::class) }) }
    assertTrue(swing.totalSeconds >= MIN_SWING_SECONDS * 0.5f, "a ball with ore takes its time")
    hurry(swing)

    await { assertTrue(amountOf(itemId) > 0, "the ore reached the bag") }
  }

  @Test
  @Order(4)
  fun `Rich Veins gives more iron or gem pieces than the rock holds`() {
    learn("M_RICH_VEINS", 5)
    // Iron or a gem, which is what the skill reaches. A novice's pack holds only a few pieces of iron, and what does
    // not fit lands at the miner's feet: that is paid all the same, so the tally is the bag and the ground together.
    val spot = oreSpots.find(positionOf(miner())) { stack ->
      !stack.isCoinMetal && (stack.itemId == items.idOf("iron_ore") || items.templateOf(stack.itemId)?.material == ItemMaterial.CRYSTAL)
    }
    val itemId = oreSpots.itemAt(spot)
    val before = minedSoFar(itemId)
    var plain = 0

    // Half of all blocks pay a piece more, so a few swings are as good as certain to show one - if each swing reaches
    // ore. A vein can be a single voxel, so every swing aims at the next voxel of the same ore.
    for (swing in 0 until RICH_VEINS_SWINGS) {
      val at = if (swing == 0) spot else oreSpots.find(positionOf(miner())) { it.itemId == itemId }
      plain += world.read { oreInBrush.scan(PickaxeMining.ballAt(at)) }.filter { it.stack.itemId == itemId }.sumOf { it.stack.amount }
      standNextTo(at)
      client.sendMessage(DigCMSG(accountId, at))
      hurry(awaitValue { assertNotNull(world.read { get(miner(), MiningSwing::class) }) })
      await { assertTrue(minedSoFar(itemId) - before >= plain, "swing $swing paid at least what the rock held") }
      if (minedSoFar(itemId) - before > plain) return
    }

    fail("$RICH_VEINS_SWINGS swings paid exactly the $plain pieces in the rock, never a piece more")
  }

  @Test
  @Order(5)
  fun `a blasting charge breaks the rock and scatters its ore on the ground`() {
    learn("M_BLASTING", 1)
    val spot = oreSpots.find(positionOf(miner())) { true }
    val itemId = oreSpots.itemAt(spot)
    val chargeId = assertNotNull(items.idOf(BLASTING_CHARGE))
    world.modify(miner()) { id -> add(id, ObtainItemIntent.CreateItemIntent(chargeId, 1)) }
    await { assertEquals(1, amountOf(chargeId)) }
    standNextTo(spot)
    world.modify(miner()) { id -> get(id, Mana::class)!!.apply { max = MANA; current = MANA } }

    val blasting = assertNotNull(skills.findByIdentifier("M_BLASTING")).id
    client.sendMessage(ActivateSkillCMSG(accountId, blasting, 1, spot, 0L))

    await { assertEquals(0, amountOf(chargeId), "the charge was spent") }
    await { assertTrue(groundStacksOf(itemId) > 0, "the ore lies on the ground") }
  }

  @Test
  @Order(6)
  fun `Gem Lore appraises a Rough Gemstone into the gem it really is`() {
    val roughGem = assertNotNull(items.idOf(ROUGH_GEM))
    val gems = RoughGemScript.SHARES.map { (identifier, _) -> assertNotNull(items.idOf(identifier)) }
    world.modify(miner()) { id -> add(id, ObtainItemIntent.CreateItemIntent(roughGem, 2)) }
    await { assertEquals(2, amountOf(roughGem)) }
    client.clearMessages()

    client.sendMessage(UseItemCMSG(accountId, playerItemOf(roughGem), ScriptArgs.EMPTY))
    val refusal = awaitValue { assertNotNull(client.tryGetLastReceived(OperationErrorSMSG::class)) }
    assertEquals(OpError.GEM_LORE_NEEDED, refusal.code)

    learn("M_GEM_LORE", 1)
    val before = gems.sumOf { amountOf(it) }
    client.sendMessage(UseItemCMSG(accountId, playerItemOf(roughGem), ScriptArgs.EMPTY))

    await { assertEquals(1, amountOf(roughGem), "one stone was appraised") }
    await { assertEquals(before + 1, gems.sumOf { amountOf(it) }, "it became one of the five gems") }
  }

  /** The sonar itself runs in the client, on the chunks it holds; the server's part is telling it the level. */
  @Test
  @Order(7)
  fun `the client learns its Resource Sonar level, which is all it needs to light up the ore`() {
    learn("M_RESOURCE_SONAR", 2)
    val sonar = assertNotNull(skills.findByIdentifier("M_RESOURCE_SONAR")).id
    client.clearMessages()

    client.sendMessage(GetSkillsCMSG(accountId))

    await {
      val listed = client.getLastReceived(SkillListSMSG::class).skills.firstOrNull { it.skillId == sonar }
      assertEquals(2, listed?.level)
    }
  }

  @Test
  @Order(8)
  fun `a mining shaft's window counts the ore left in its reach, and the count falls when ore is dug`() {
    growStronger()
    val room = world.read { getOrThrow(miner(), CarryCapacity::class).max - getOrThrow(miner(), Inventory::class).totalWeight }
    val ore = oreSpots.find(positionOf(miner())) { stack ->
      (items.baseLevelOf(stack.itemId) ?: 0) <= UNTRAINED_CAP && (items.templateOf(stack.itemId)?.weight ?: 0) * stack.amount <= room
    }
    val itemId = oreSpots.itemAt(ore)
    val shaftAt = ore + Vec3L(0, 0, ShaftOre.TOP_CLEARANCE + 1)
    val masterId = connectionInfoService.getMasterId(accountId)
    val shaftId = structures.place(StaticEntityKind.MINING_SHAFT, masterId, accountId, shaftAt, 0f, 0, 0).id
    val shaft = world.read {
      createEntity { id ->
        add(id, PropPose(shaftAt, yaw = 0f))
        add(id, PlayerStructureIdentity(shaftId, accountId, 1L))
        add(id, StaticVisual(StaticEntityKind.MINING_SHAFT, variant = 0, heightDm = 40, halfLengthDm = 20, halfWidthDm = 20))
      }
    }

    try {
      val before = clickShaft(shaft, shaftAt)
      assertEquals(shaftId, before.structureId)
      assertFalse(before.cannotMine)
      assertTrue((before.ore[itemId] ?: 0) > 0, "the shaft sees the ore below it")

      standNextTo(ore)
      client.sendMessage(DigCMSG(accountId, ore + ABOVE))
      hurry(awaitValue { assertNotNull(world.read { get(miner(), MiningSwing::class) }) })
      await { assertTrue(world.read { get(miner(), MiningSwing::class) } == null, "the swing landed") }

      await {
        val after = clickShaft(shaft, shaftAt)
        assertTrue((after.ore[itemId] ?: 0) < before.ore.getValue(itemId), "the count fell")
      }
    } finally {
      world.modify(shaft) { id -> destroy(id) }
      structures.remove(shaftId, 0, 0)
    }
  }

  private fun clickShaft(shaft: EntityId, shaftAt: Vec3L): MiningShaftSMSG {
    world.modify(miner()) { id -> get(id, Position::class)!!.apply { x = shaftAt.x + 1; y = shaftAt.y; z = shaftAt.z } }
    client.clearMessages()
    client.sendMessage(InteractEntityCMSG(accountId, shaft, ScriptArgs.EMPTY))

    return awaitValue { assertNotNull(client.tryGetLastReceived(MiningShaftSMSG::class)).also { assertTrue(it.opened) } }
  }

  /** Ore no untrained miner may break, so that both scenarios aim at the same kind of rock. */
  /** Ore a novice must be trained for, and light enough that a rich voxel of it still fits the bag. */
  private fun hardOre(): Vec3L {
    val room = world.read { getOrThrow(miner(), CarryCapacity::class).max - getOrThrow(miner(), Inventory::class).totalWeight }
    return oreSpots.find(positionOf(miner())) { stack ->
      (items.baseLevelOf(stack.itemId) ?: 0) > UNTRAINED_CAP && (items.templateOf(stack.itemId)?.weight ?: 0) * stack.amount <= room
    }
  }

  /**
   * The scenarios before fill the novice's pack, by a random amount: Rich Veins pays extra pieces. With no room left
   * no ore in the world "fits the bag". Levels widen the pack; mining skill, not level, decides what a miner may break.
   */
  private fun growStronger() {
    val before = world.read { getOrThrow(miner(), CarryCapacity::class).max }
    world.modify(miner()) { id -> repeat(LEVELS_FOR_A_WIDER_PACK) { get(id, Level::class)!!.inc() } }
    await { assertTrue(world.read { getOrThrow(miner(), CarryCapacity::class).max } > before) }
  }

  /** Inside the rock is fine: the server checks reach, not whether the miner could stand there. */
  private fun standNextTo(ore: Vec3L) {
    world.modify(miner()) { id -> get(id, Position::class)!!.apply { x = ore.x + 1; y = ore.y; z = ore.z + 1 } }
  }

  /** A real swing lasts minutes; the countdown is the system's business, not this scenario's. */
  private fun hurry(swing: MiningSwing) {
    world.modify(miner()) { id -> add(id, MiningSwing(swing.accountId, swing.ball, HURRIED_SECONDS)) }
  }

  private fun learn(identifier: String, level: Int) {
    val skillId = assertNotNull(skills.findByIdentifier(identifier)).id
    world.modify(miner()) { id -> get(id, KnownSkills::class)!!.learnOrUpdate(skillId, level) }
  }

  private fun groundStacksOf(itemId: Long): Int {
    var found = 0
    world.read { query(GroundItemStack::class).each { _ -> if (get<GroundItemStack>().itemId == itemId) found++ } }

    return found
  }

  /** What mining has paid of [itemId]: in the bag, plus what did not fit and lies on the ground. */
  private fun minedSoFar(itemId: Long): Int {
    var onGround = 0
    world.read {
      query(GroundItemStack::class).each { _ ->
        val stack = get<GroundItemStack>()
        if (stack.itemId == itemId) onGround += stack.amount
      }
    }

    return amountOf(itemId) + onGround
  }

  private fun amountOf(itemId: Long): Int {
    return world.read { getOrThrow(miner(), Inventory::class).getItems().filter { it.itemId == itemId }.sumOf { it.amount } }
  }

  private fun playerItemOf(itemId: Long): Long {
    return world.read { getOrThrow(miner(), Inventory::class).getItems().first { it.itemId == itemId }.playerItemId }
  }

  private fun pickaxe(): Long {
    val pickaxeId = assertNotNull(items.idOf(PICKAXE))
    return world.read { getOrThrow(miner(), Inventory::class).getItems().first { it.itemId == pickaxeId }.playerItemId }
  }

  private fun positionOf(entityId: EntityId): Vec3L = world.read { getOrThrow(entityId, Position::class).toVec3L() }

  private fun miner(): EntityId = connectionInfoService.getSelectedMasterEntityId(accountId)

  private fun <T : Any> awaitValue(fn: () -> T): T {
    var result: T? = null
    await { result = fn() }
    return result!!
  }

  private companion object {
    const val LOGIN_ACCOUNT_ID = 60L
    const val PICKAXE = "pickaxe"
    const val MINER_LEVEL = 20
    const val UNTRAINED_CAP = 10
    const val LEVELS_FOR_A_WIDER_PACK = 50
    const val MIN_SWING_SECONDS = 30f
    const val HURRIED_SECONDS = 0.2f
    const val RICH_VEINS_SWINGS = 6
    const val BLASTING_CHARGE = "blasting_charge"
    const val ROUGH_GEM = "rough_gem"
    const val MANA = 500

    /** The tile a click on the top of a block names: the air above it. */
    val ABOVE = Vec3L(0, 0, 1)
  }
}
