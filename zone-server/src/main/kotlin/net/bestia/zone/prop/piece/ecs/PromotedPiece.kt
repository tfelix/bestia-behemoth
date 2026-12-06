package net.bestia.zone.prop.piece.ecs

import net.bestia.zone.ecs.core.Component

/**
 * A building piece that is an entity for as long as somebody is fighting it; see `PiecePromotion`.
 *
 * @property lastHp the health last written back to the piece's row
 * @property idleSeconds how long its health has not changed
 */
class PromotedPiece(
  var lastHp: Int,
  var idleSeconds: Float = 0f,
) : Component
