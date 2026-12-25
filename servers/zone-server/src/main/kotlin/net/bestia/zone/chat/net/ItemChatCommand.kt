package net.bestia.zone.chat.net

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.account.Authority
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.item.ecs.grantItems
import net.bestia.zone.item.persistence.ItemRepository
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component
import net.bestia.zone.chat.ChatCommand

/**
 * Spawns items via [ObtainItemIntent.CreateItemIntent], the same "create an item out of thin air"
 * mechanism used for e.g. quest rewards - so it gets the same capacity checks and drop-to-ground
 * fallback as everything else instead of bypassing them.
 */
@Component
class ItemChatCommand(
  private val itemRepository: ItemRepository,
  private val connectionInfoService: ConnectionInfoService,
  private val world: WorldView
) : ChatCommand() {

  companion object {
    private val LOG = KotlinLogging.logger { }
    private val CMD_REGEX = Regex("""^/item\s+(\S+)\s+(\d+)$""")
  }

  override fun getHelpText(): String {
    return "/item <ITEM_ID | ITEM_DB_NAME> <AMOUNT> - Spawns an item for the command user or the given player id."
  }

  override val requiredAuthority: Authority = Authority.ITEM

  override fun isMatch(cmdText: String): Boolean {
    return CMD_REGEX.matches(cmdText.trim())
  }

  override fun execute(playerId: Long, cmdText: String): Boolean {
    val match = CMD_REGEX.find(cmdText.trim()) ?: return false

    val itemArg = match.groupValues[1]
    val amount = match.groupValues[2].toInt()

    val activeEntityId = connectionInfoService.getActiveEntityId(playerId)

    val item = itemArg.toLongOrNull()
      ?.let { itemRepository.findByIdOrNull(it) }
      ?: itemRepository.findByIdentifier(itemArg)

    if (item == null) {
      LOG.warn { "Item command failed: item '$itemArg' not found" }
      return false
    }

    world.modify(activeEntityId) { id ->
      grantItems(id, listOf(ObtainItemIntent.CreateItemIntent(itemId = item.id, amount = amount)))
    }

    LOG.info { "Queued create-item intent: ${amount}x ${item.identifier} for entity $activeEntityId (player $playerId)" }

    return true
  }
}
