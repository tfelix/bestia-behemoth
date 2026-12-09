package net.bestia.zone.boot

import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.chest.ChestStorages
import net.bestia.zone.prop.persistence.PlayerStructureRepository
import net.bestia.zone.structure.StructureCollision
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Loads what players have built, so [net.bestia.zone.prop.PlayerStructureSource] can answer per chunk
 * column from memory rather than querying the table from the tick thread.
 *
 * Grouped with [WorldObjectDivergenceBootRunner] (`@Order(3)`) under "things about the world" - both exist so
 * that materialising a column asks nothing of the database. Unlike that one this needs nothing off
 * [net.bestia.zone.world.WorldService]: a structure is named by its own row, not by a lattice cell, so there is
 * no version to check it against.
 */
@Component
@Order(4)
class PlayerStructureBootRunner(
  private val registry: PlayerStructureRegistry,
  private val structures: PlayerStructureRepository,
  private val masters: MasterRepository,
  private val collision: StructureCollision,
  private val chests: ChestStorages,
  private val ownedCells: OwnedCells,
) : CommandLineRunner {

  @Transactional
  override fun run(vararg args: String?) {
    nameOwnerAccounts()
    registry.loadWithin(ownedCells.current())
    chests.load(registry.all().filter { it.kind == StaticEntityKind.CHEST }.map { it.id })
    standBuildingPieces()
  }

  /** Sites too: a piece being built already holds its cells, so nothing else is built into them meanwhile. */
  private fun standBuildingPieces() {
    val pieces = registry.all()
      .filter { collision.isPiece(it.kind) }
      .map { StructureCollision.Standing(it.id, it.kind, it.position, it.yaw) }

    collision.standAll(pieces)
  }

  /** A structure is given its owner's account when it is placed; rows written before that are named here. */
  private fun nameOwnerAccounts() {
    val unnamed = structures.findAllByOwnerAccountIdIsNull()
    if (unnamed.isEmpty()) {
      return
    }

    val accountOfMaster = masters.findAllById(unnamed.map { it.ownerMasterId }.toSet())
      .associate { it.id to it.account.id }
    unnamed.forEach { it.ownerAccountId = accountOfMaster[it.ownerMasterId] }
  }
}
