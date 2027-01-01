package net.bestia.loadtest.play

import net.bestia.loadtest.GameConnection
import net.bestia.loadtest.WalkOrder
import net.bestia.protocol.AttackEntityCmsgProto.AttackEntityCMSG
import net.bestia.protocol.ChatCmsgProto.ChatCMSG
import net.bestia.protocol.ChatCmsgProto.Mode
import net.bestia.protocol.ConversationEndCmsgProto.ConversationEndCMSG
import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.protocol.EquipItemCMSGProto.EquipItemCMSG
import net.bestia.protocol.InteractEntityCMSGProto.InteractEntityCMSG
import net.bestia.protocol.InventoryComponentSMSGProto.InventoryItem
import net.bestia.protocol.LootItemCMSGProto.LootItemCMSG
import net.bestia.protocol.DamageEntitySMSGProto.DamageEntitySMSG
import net.bestia.protocol.RespawnCmsgProto.RespawnCMSG
import net.bestia.protocol.UnequipItemCMSGProto.UnequipItemCMSG
import net.bestia.protocol.UseItemCMSGProto.UseItemCMSG
import net.bestia.protocol.Vec3OuterClass.Vec3
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit

/** One bot's body in the world: what it sees and carries, and everything it can do. */
class Avatar(
  val accountId: Long,
  private val entityId: Long,
  startsAt: Vec3,
  val seen: SeenWorld,
  private val connection: GameConnection,
  private val counters: ActivityCounters
) {

  private val self = seen.entity(entityId).also { if (it.tile == null) it.placeAt(startsAt) }
  private val answers = LinkedBlockingQueue<Envelope>()

  @Volatile
  private var lastAttackerId = 0L
  private var lastPotionAt = System.nanoTime()
  private var lastWalkOrderAt = System.nanoTime() - WALK_ORDER_EVERY_NANOS

  private val inventory: List<InventoryItem>
    get() = self.inventory

  val isDead: Boolean
    get() = self.isDead

  val isWalking: Boolean
    get() = self.isWalking

  val destination: Vec3?
    get() = self.destination

  val tile: Vec3
    get() = checkNotNull(self.tile) { "the own position is known from the start" }

  /** Who struck this body last, as long as it is still in view. */
  val attacker: SeenEntity?
    get() = lastAttackerId.takeIf { it != 0L && seen.isInView(it) }?.let(seen::entity)

  fun metresTo(target: Vec3): Double {
    return Tiles.metresBetween(tile, target)
  }

  fun answered(envelope: Envelope) {
    if (envelope.messageCase in ANSWERS) {
      answers.add(envelope)
    }
  }

  fun sawDamage(hit: DamageEntitySMSG) {
    if (hit.entityId == entityId) {
      lastAttackerId = hit.sourceEntityId
    }
  }

  /** Sends a question and waits for one of the [expected] answers. An error counts as one. */
  fun ask(vararg expected: MessageCase, question: Envelope.Builder.() -> Unit): Envelope? {
    answers.clear()
    connection.send(question)
    val deadline = System.nanoTime() + ANSWER_WITHIN_NANOS
    while (true) {
      val answer = answers.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
      if (answer == null) {
        counters.count("no answer")
        return null
      }
      if (answer.messageCase == MessageCase.OPERATION_ERROR) {
        return null
      }
      if (answer.messageCase in expected) {
        return answer
      }
    }
  }

  /**
   * Sets off straight to [target], at most as far as one walk goes. The zone plans a way of its own when a step of
   * the straight line is blocked.
   */
  fun walkTo(target: Vec3, stopWithin: Int = 0) {
    // The zone needs a moment to plan its own way after a click at a wall; a player does not click faster either.
    if (System.nanoTime() - lastWalkOrderAt < WALK_ORDER_EVERY_NANOS) {
      return
    }
    val from = checkNotNull(self.nextTile)
    val steps = Tiles.straightLine(from, target, stopWithin, MAX_STEPS)
    if (steps.isEmpty()) {
      return
    }
    val joined = if (self.isWalking) listOf(from) + steps else steps
    lastWalkOrderAt = System.nanoTime()
    connection.send { moveEntity = WalkOrder.of(entityId, joined) }
  }

  /**
   * Walks up to somebody who may be walking too.
   *
   * @return false when they left the view, or could not be reached in time
   */
  fun approach(other: SeenEntity, within: Int): Boolean {
    val deadline = System.nanoTime() + APPROACH_WITHIN_NANOS
    while (System.nanoTime() < deadline && !isDead && seen.isInView(other.id)) {
      val target = other.tile ?: return false
      if (metresTo(target) <= within) {
        return true
      }
      if (!isWalking) {
        walkTo(target, stopWithin = (within - 1).coerceAtLeast(0))
      }
      Thread.sleep(LOOK_EVERY_MILLIS)
    }
    return false
  }

  fun strollAround(center: Vec3, radius: Long) {
    if (isWalking) {
      return
    }
    val random = ThreadLocalRandom.current()
    walkTo(Tiles.at(center.x + random.nextLong(-radius, radius + 1), center.y + random.nextLong(-radius, radius + 1), center.z))
  }

  fun attack(target: SeenEntity) {
    connection.send { attackEntity = AttackEntityCMSG.newBuilder().setEntityId(target.id).build() }
  }

  fun pickUp(item: SeenEntity) {
    connection.send { lootItem = LootItemCMSG.newBuilder().setEntityId(item.id).build() }
  }

  fun interactWith(target: SeenEntity, vararg expected: MessageCase): Envelope? {
    return ask(*expected) { interactEntity = InteractEntityCMSG.newBuilder().setEntityId(target.id).build() }
  }

  fun drinkWhenHurt() {
    if (!self.isHurt || isDead || System.nanoTime() - lastPotionAt < POTION_EVERY_NANOS) {
      return
    }
    val potion = held(Items.NOVICE_HEALTH_POTION) ?: return
    lastPotionAt = System.nanoTime()
    use(potion)
    counters.count("potions")
  }

  private fun use(item: InventoryItem) {
    connection.send { useItem = UseItemCMSG.newBuilder().setPlayerItemId(item.playerItemId).build() }
  }

  fun equip(item: InventoryItem, slot: Int) {
    connection.send { equipItem = EquipItemCMSG.newBuilder().setPlayerItemId(item.playerItemId).setSlot(slot).build() }
  }

  fun unequip(slot: Int) {
    connection.send { unequipItem = UnequipItemCMSG.newBuilder().setSlot(slot).build() }
  }

  /** Lets [person] go, who stands still while they are talked to. */
  fun endTalk(person: SeenEntity) {
    connection.send { conversationEnd = ConversationEndCMSG.newBuilder().setEntityId(person.id).build() }
  }

  fun say(line: String, mode: Mode) {
    connection.send { chatCmsg = ChatCMSG.newBuilder().setText(line).setMode(mode).build() }
  }

  fun respawn() {
    connection.send { respawn = RespawnCMSG.getDefaultInstance() }
  }

  fun held(itemId: Int): InventoryItem? {
    return inventory.firstOrNull { it.itemId == itemId }
  }

  fun amountOf(itemId: Int): Int {
    return inventory.filter { it.itemId == itemId }.sumOf { it.amount }
  }

  private companion object {
    /** The zone's `maxMovePathSteps`, less the tile a running walk is joined on. */
    const val MAX_STEPS = 63
    const val LOOK_EVERY_MILLIS = 300L
    val ANSWER_WITHIN_NANOS = TimeUnit.SECONDS.toNanos(3)
    val POTION_EVERY_NANOS = TimeUnit.SECONDS.toNanos(2)
    val WALK_ORDER_EVERY_NANOS = TimeUnit.MILLISECONDS.toNanos(1_000)
    val APPROACH_WITHIN_NANOS = TimeUnit.SECONDS.toNanos(25)
    val ANSWERS = setOf(
      MessageCase.CONVERSATION, MessageCase.SHOP_OFFER, MessageCase.SHOP_QUOTE_RESULT, MessageCase.OPERATION_ERROR
    )
  }
}
