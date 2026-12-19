package net.bestia.zone.chat.net

import net.bestia.account.Authority
import net.bestia.zone.chat.ChatCommand
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.cluster.CellOwnerStore
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.move.CellMove
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.stereotype.Component

/** Shows which node simulates which ground, and moves a move group to another node while both run. */
@Component
class CellsChatCommand(
  private val connectionInfoService: ConnectionInfoService,
  private val store: CellOwnerStore,
  private val worldCells: WorldCells,
  private val move: CellMove,
  private val world: WorldView,
  private val out: OutMessageProcessor,
) : ChatCommand() {

  override val requiredAuthority: Authority = Authority.CLUSTER

  override fun getHelpText(): String {
    return "/cells - Which node owns how many cells, and the move group you stand in. /cells move <GROUP|here> " +
      "<NODE> - Gives a move group to another running node."
  }

  override fun isMatch(cmdText: String): Boolean {
    return CMD_REGEX.matches(cmdText.trim())
  }

  override fun execute(playerId: Long, cmdText: String): Boolean {
    val match = CMD_REGEX.find(cmdText.trim()) ?: return false
    val (group, node) = match.destructured
    if (group.isEmpty()) {
      tell(playerId, describe(playerId))
      return true
    }

    val groupId = if (group == "here") groupAt(playerId) else group.toIntOrNull()
    if (groupId == null) {
      tell(playerId, "You stand in no cell.")
      return true
    }
    tell(playerId, "Moving group $groupId to node $node ...")
    // The move waits for the database and the other node. The answer comes when it is over.
    move.request(groupId, node.toInt()).thenAccept { tell(playerId, it) }
    return true
  }

  private fun describe(playerId: Long): String {
    val rows = store.all()
    val byNode = rows.groupingBy { it.nodeId }.eachCount().toSortedMap()
      .map { (node, cells) -> "node $node: $cells cells" }.joinToString(", ").ifEmpty { "no cells claimed" }
    val here = groupAt(playerId)?.let { group -> "group $group (${rows.count { it.moveGroup == group }} cells)" } ?: "no cell"

    return "$byNode. You stand in $here."
  }

  private fun groupAt(playerId: Long): Int? {
    val entity = connectionInfoService.getActiveEntityId(playerId)
    val at = world.read { get(entity, Position::class)?.toVec3L() } ?: return null
    val cell = worldCells.of(at)

    return store.all().firstOrNull { it.cell == cell }?.moveGroup
  }

  private fun tell(playerId: Long, text: String) {
    out.sendToPlayer(playerId, ChatSMSG(text = text, type = ChatType.COMMAND))
  }

  private companion object {
    val CMD_REGEX = Regex("^/cells(?:\\s+move\\s+(here|\\d+)\\s+(\\d+))?$")
  }
}
