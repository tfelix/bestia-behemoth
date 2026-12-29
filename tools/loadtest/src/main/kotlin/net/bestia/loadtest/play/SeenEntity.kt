package net.bestia.loadtest.play

import net.bestia.protocol.InventoryComponentSMSGProto.InventoryItem
import net.bestia.protocol.StateBatchSmsgProto.ComponentDelta
import net.bestia.protocol.Vec3OuterClass.Vec3
import net.bestia.protocol.VisualComponentProto.VisualKind

/** What a client knows about one entity in view. The reading thread writes it, the playing thread reads it. */
class SeenEntity(val id: Long) {

  private var visualKind: VisualKind? = null
  private var standsAt: Vec3? = null
  private var walk: Walk? = null
  private var metresPerSecond = DEFAULT_SPEED
  private var isTownsperson = false
  private var isPlayer = false
  private var isTamed = false
  private var lootHolders: List<Long> = emptyList()
  private var healthShare = 1.0

  @get:Synchronized
  var isDead = false
    private set

  /** Only the zone's message about the own body carries one. */
  @get:Synchronized
  var inventory: List<InventoryItem> = emptyList()
    private set

  @get:Synchronized
  val isWalking: Boolean
    get() = walk != null

  @get:Synchronized
  val tile: Vec3?
    get() = walk?.tileNow() ?: standsAt

  /** Where a walk sent now has to begin: on the tile being stepped onto, or beside the one stood on. */
  @get:Synchronized
  val nextTile: Vec3?
    get() = walk?.nextTile() ?: standsAt

  @get:Synchronized
  val destination: Vec3?
    get() = walk?.end

  @get:Synchronized
  val isHurt: Boolean
    get() = healthShare < HURT_BELOW

  /** 0 until the zone told it. */
  @get:Synchronized
  var level = 0
    private set

  @get:Synchronized
  val isTalker: Boolean
    get() = isTownsperson

  @get:Synchronized
  val isWildCreature: Boolean
    get() = visualKind == VisualKind.BESTIA && !isTownsperson && !isPlayer && !isTamed && !isDead

  @Synchronized
  fun isLootFor(accountId: Long): Boolean {
    return visualKind == VisualKind.ITEM && (lootHolders.isEmpty() || accountId in lootHolders)
  }

  @Synchronized
  fun placeAt(tile: Vec3) {
    standsAt = tile
    walk = null
  }

  @Synchronized
  fun apply(delta: ComponentDelta) {
    when (delta.componentCase) {
      ComponentDelta.ComponentCase.POSITION -> standsAt = delta.position.position
      ComponentDelta.ComponentCase.PATH -> followPath(delta)
      ComponentDelta.ComponentCase.SPEED -> metresPerSecond = delta.speed.speed
      ComponentDelta.ComponentCase.VISUAL -> visualKind = delta.visual.kind
      ComponentDelta.ComponentCase.HEALTH -> healthShare = delta.health.current.toDouble() / delta.health.max.coerceAtLeast(1)
      ComponentDelta.ComponentCase.LEVEL -> level = delta.level.level
      ComponentDelta.ComponentCase.DEAD -> isDead = !delta.dead.removed
      ComponentDelta.ComponentCase.TOWNSFOLK_VISUAL -> isTownsperson = true
      ComponentDelta.ComponentCase.MASTER_VISUAL -> isPlayer = true
      ComponentDelta.ComponentCase.BESTIA_TAG -> isTamed = true
      ComponentDelta.ComponentCase.INVENTORY -> inventory = delta.inventory.itemsList
      ComponentDelta.ComponentCase.LOOT_CLAIM ->
        lootHolders = if (delta.lootClaim.removed) emptyList() else delta.lootClaim.holderAccountIdsList
      else -> Unit
    }
  }

  private fun followPath(delta: ComponentDelta) {
    val reached = walk?.tileNow() ?: standsAt
    val next = Walk.of(delta.path, reached, metresPerSecond)
    // A stop without a position is a walk that ended before its first step, or one walked to its end.
    standsAt = when {
      next != null -> reached
      delta.path.hasStopPosition() -> delta.path.stopPosition
      else -> walk?.end ?: standsAt
    }
    walk = next
  }

  private companion object {
    const val DEFAULT_SPEED = 4.0f
    const val HURT_BELOW = 0.5
  }
}
