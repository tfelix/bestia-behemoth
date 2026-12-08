package net.bestia.loadtest

import net.bestia.bnet.proto.AuthenticationProto.Authentication
import net.bestia.bnet.proto.AuthenticationProto.ProtocolVersion
import net.bestia.bnet.proto.ChunkManifestSMSGProto.ChunkManifestSMSG
import net.bestia.bnet.proto.ChunkRequestCMSGProto.ChunkRequestCMSG
import net.bestia.bnet.proto.CreateMasterProto.CreateMasterCMSG
import net.bestia.bnet.proto.EnvelopeProto.Envelope
import net.bestia.bnet.proto.EnvelopeProto.Envelope.MessageCase
import net.bestia.bnet.proto.GetSelfProto.GetSelfCMSG
import net.bestia.bnet.proto.ListMasterProto.GetMasterCMSG
import net.bestia.bnet.proto.MasterProto.EffortValues
import net.bestia.bnet.proto.MasterProto.Master
import net.bestia.bnet.proto.MoveEntityProto.MoveEntity
import net.bestia.bnet.proto.OperationSuccessProto.OpSuccess
import net.bestia.bnet.proto.PingOuterClass.Ping
import net.bestia.bnet.proto.PathComponentSMSGProto.PathComponentSMSG
import net.bestia.bnet.proto.SelectMasterProto.SelectMasterCMSG
import net.bestia.bnet.proto.StateBatchSmsgProto.StateBatchSMSG
import net.bestia.bnet.proto.Vec3OuterClass.Vec3
import java.net.InetAddress
import java.util.concurrent.ThreadLocalRandom

/**
 * One simulated player: logs in, makes a master on its first run, selects it and then walks around its
 * start point. It asks for every chunk the zone announces, like the real client with an empty cache.
 *
 * A walk is sent as tile steps, as the real client sends its own path. One far waypoint instead would make the
 * zone search a path for every move, which no player causes.
 */
class Bot(
  private val index: Int,
  private val options: LoadTestOptions,
  private val tokens: LoginTokens,
  private val counters: FleetCounters
) {

  private val accountId = options.firstAccountId + index

  @Volatile
  private var connection: GameConnection? = null

  @Volatile
  private var stopped = false

  private var masterEntityId = 0L
  private var home: Vec3? = null

  @Volatile
  private var standsAt: Vec3? = null

  @Volatile
  private var walkEndsAt: Vec3? = null
  private var countsAsPlaying = false

  fun start() {
    Thread.ofVirtual().name("bot-$index").start { run() }
  }

  fun stop() {
    stopped = true
    connection?.close()
  }

  private fun run() {
    try {
      val opened = GameConnection(options.host, options.port, sourceAddress(), counters.bytesReceived)
      connection = opened
      opened.send { authentication = authenticationFrame() }
      Thread.ofVirtual().name("bot-$index-play").start { play(opened) }
      while (!stopped) {
        handle(opened, opened.receive())
      }
    } catch (e: Exception) {
      if (!stopped) {
        counters.failed.incrementAndGet()
        System.err.println("bot $index (account $accountId) lost: $e")
      }
    } finally {
      if (countsAsPlaying) {
        counters.playing.decrementAndGet()
      }
      connection?.close()
    }
  }

  private fun handle(connection: GameConnection, envelope: Envelope) {
    counters.messagesReceived.incrementAndGet()
    when (envelope.messageCase) {
      MessageCase.AUTHENTICATION_SUCCESS -> connection.send { getMaster = GetMasterCMSG.getDefaultInstance() }
      MessageCase.MASTER -> createOrSelectMaster(connection, envelope.master)
      MessageCase.OPERATION_SUCCESS -> if (envelope.operationSuccess.code == OpSuccess.MASTER_CREATED) {
        connection.send { getMaster = GetMasterCMSG.getDefaultInstance() }
      }
      MessageCase.SELF -> enterWorld(envelope.self.masterEntityId)
      MessageCase.STATE_BATCH -> followOwnWalk(envelope.stateBatch)
      MessageCase.CHUNK_MANIFEST -> requestChunks(connection, envelope.chunkManifest)
      MessageCase.OPERATION_ERROR -> if (!countsAsPlaying) {
        throw IllegalStateException("refused during login: ${envelope.operationError.code}")
      }
      MessageCase.DISCONNECTED -> throw IllegalStateException("disconnected: ${envelope.disconnected.reason}")
      else -> Unit
    }
  }

  private fun createOrSelectMaster(connection: GameConnection, masters: Master) {
    val existing = masters.masterList.firstOrNull()
    if (existing == null) {
      connection.send { createMaster = newMaster(masters) }
      return
    }
    home = existing.position
    standsAt = existing.position
    connection.send { selectMaster = SelectMasterCMSG.newBuilder().setMasterId(existing.masterId).build() }
    connection.send { getSelf = GetSelfCMSG.getDefaultInstance() }
  }

  private fun newMaster(masters: Master): CreateMasterCMSG {
    check(masters.spawnPointsCount > 0) { "the zone offers no spawn point" }
    val spawnPoint = when (options.spawn) {
      LoadTestOptions.SpawnChoice.SPREAD -> masters.getSpawnPoints(index % masters.spawnPointsCount)
      LoadTestOptions.SpawnChoice.CROWD -> masters.getSpawnPoints(0)
    }
    return CreateMasterCMSG.newBuilder()
      .setName(lettersOnlyName())
      .setSpawnPointId(spawnPoint.id)
      .setEffortValues(BALANCED_EFFORT_VALUES)
      .setSlot(0)
      .build()
  }

  /** Unique per account and made of letters only, which the zone's name rule accepts for certain. */
  private fun lettersOnlyName(): String {
    val suffix = StringBuilder()
    var rest = accountId
    do {
      suffix.append('a' + (rest % 26).toInt())
      rest /= 26
    } while (rest > 0)
    return "Bot$suffix"
  }

  private fun enterWorld(entityId: Long) {
    masterEntityId = entityId
    if (!countsAsPlaying) {
      countsAsPlaying = true
      counters.playing.incrementAndGet()
    }
  }

  private fun requestChunks(connection: GameConnection, manifest: ChunkManifestSMSG) {
    if (manifest.addedCount == 0) {
      return
    }
    val request = ChunkRequestCMSG.newBuilder()
    manifest.addedList.forEach { request.addChunks(it.pos) }
    connection.send { chunkRequest = request.build() }
  }

  private fun play(connection: GameConnection) {
    try {
      var sincePing = 0L
      while (!stopped) {
        val pause = jittered(options.moveInterval.toMillis())
        Thread.sleep(pause)
        sincePing += pause
        if (sincePing >= PING_MILLIS) {
          sincePing = 0
          connection.send { ping = Ping.getDefaultInstance() }
        }
        if (options.behaviour == LoadTestOptions.Behaviour.WALK) {
          walkSomewhere(connection)
        }
      }
    } catch (e: Exception) {
      // The reader reports a lost connection; this loop only has to end with it.
    }
  }

  private fun followOwnWalk(batch: StateBatchSMSG) {
    for (update in batch.updatesList) {
      if (update.entityId != masterEntityId) {
        continue
      }
      for (delta in update.componentsList) {
        if (delta.hasPosition()) {
          standsAt = delta.position.position
        }
        if (delta.hasPath()) {
          followPath(delta.path)
        }
      }
    }
  }

  private fun followPath(path: PathComponentSMSG) {
    val isStop = !path.hasPath() || !path.path.hasFirst()
    if (!isStop) {
      walkEndsAt = endOf(path)
      return
    }
    // A stop without a position is a walk that ended before its first step, or one walked to its end.
    standsAt = if (path.hasStopPosition()) path.stopPosition else walkEndsAt ?: standsAt
    walkEndsAt = null
  }

  private fun endOf(path: PathComponentSMSG): Vec3 {
    val deltas = path.path.deltasList
    var x = path.path.first.x
    var y = path.path.first.y
    var z = path.path.first.z
    for (i in 0 until deltas.size - 2 step 3) {
      x += deltas[i]
      y += deltas[i + 1]
      z += deltas[i + 2]
    }
    return Vec3.newBuilder().setX(x).setY(y).setZ(z).build()
  }

  /** Waits for the walk under way to end: only the zone knows how far along it the master is. */
  private fun walkSomewhere(connection: GameConnection) {
    val start = home ?: return
    val from = standsAt ?: return
    if (masterEntityId == 0L || walkEndsAt != null) {
      return
    }
    val random = ThreadLocalRandom.current()
    val radius = options.walkRadius
    val targetX = start.x + random.nextLong(-radius, radius + 1)
    val targetY = start.y + random.nextLong(-radius, radius + 1)

    val move = MoveEntity.newBuilder().setEntityId(masterEntityId)
    var x = from.x
    var y = from.y
    while ((x != targetX || y != targetY) && move.waypointsCount < MAX_STEPS) {
      x += java.lang.Long.signum(targetX - x)
      y += java.lang.Long.signum(targetY - y)
      move.addWaypoints(Vec3.newBuilder().setX(x).setY(y).setZ(from.z))
    }
    if (move.waypointsCount == 0) {
      return
    }
    connection.send { moveEntity = move.build() }
  }

  private fun jittered(millis: Long): Long {
    return millis / 2 + ThreadLocalRandom.current().nextLong(millis)
  }

  private fun authenticationFrame(): Authentication {
    return Authentication.newBuilder()
      .setToken(tokens.forAccount(accountId))
      .setClientVersion("loadtest")
      .setProtocolVersion(ProtocolVersion.PROTOCOL_VERSION_CURRENT_VALUE)
      .build()
  }

  /**
   * The zone allows a few connections per address. On loopback every 127.x.y.z is a valid source, so the
   * bots spread over them and the zone keeps its limit.
   */
  private fun sourceAddress(): InetAddress? {
    if (!InetAddress.getByName(options.host).isLoopbackAddress) {
      return null
    }
    val group = index / BOTS_PER_SOURCE_ADDRESS
    return InetAddress.getByAddress(
      byteArrayOf(127, (1 + group / 250).toByte(), (group % 250).toByte(), 1)
    )
  }

  private companion object {
    const val BOTS_PER_SOURCE_ADDRESS = 8
    const val PING_MILLIS = 10_000L

    /** The zone's `maxMovePathSteps`; it cuts a longer walk. */
    const val MAX_STEPS = 64

    /** 9 in each attribute spends the creation budget of 84 points exactly. */
    val BALANCED_EFFORT_VALUES: EffortValues = EffortValues.newBuilder()
      .setStrength(9).setAgility(9).setVitality(9)
      .setIntelligence(9).setDexterity(9).setWillpower(9)
      .build()
  }
}
