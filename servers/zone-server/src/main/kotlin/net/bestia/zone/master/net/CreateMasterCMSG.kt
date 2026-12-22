package net.bestia.zone.master.net

import net.bestia.protocol.CreateMasterProto
import net.bestia.protocol.MasterProto
import net.bestia.zone.master.status.StatusAttribute
import net.bestia.zone.message.CMSG
import net.bestia.zone.util.AccountId
import java.awt.Color
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.master.GeneralMasterException

data class CreateMasterCMSG(
  override val playerId: Long,
  val name: String,
  val hairColor: Color,
  val skinColor: Color,
  val hair: Hairstyle,
  val face: Face,
  val body: BodyType,
  /**
   * Id of the chosen [net.bestia.zone.world.persistence.MasterSpawnPoint]. Required - a client that leaves the
   * presence-less `uint32` unset sends 0, which matches no spawn point and gets the request refused with
   * [MasterErrorSMSG.MasterErrorCode.INVALID_SPAWN_POINT] like any other unknown id.
   */
  val spawnPointId: Int,
  /**
   * The account slot (from 0) the new master is pinned to. Checked by [net.bestia.zone.master.MasterFactory] against
   * the account's slot count and its existing masters - a client that leaves the presence-less `uint32` unset
   * sends 0, which is a perfectly good slot and is refused only when a master already holds it.
   */
  val slot: Int,
  /**
   * The starting effort value per attribute as picked on the creation screen. Validated by
   * [net.bestia.zone.master.MasterFactory] against the creation budget - a distribution that does not spend it exactly is
   * refused, including the all-zero one a client that leaves the message unset sends.
   */
  val effortValues: Map<StatusAttribute, Int>
) : CMSG {
  companion object {
    fun fromBnet(accountId: AccountId, msg: CreateMasterProto.CreateMasterCMSG): CreateMasterCMSG {
      return CreateMasterCMSG(
        playerId = accountId,
        name = msg.name,
        hairColor = mapColor(msg.hairColor),
        skinColor = mapColor(msg.skinColor),
        hair = mapHairstyle(msg.hair),
        face = mapFace(msg.face),
        body = mapBodyType(msg.body),
        spawnPointId = msg.spawnPointId,
        slot = msg.slot,
        effortValues = mapEffortValues(msg.effortValues)
      )
    }

    private fun mapEffortValues(effortValues: MasterProto.EffortValues): Map<StatusAttribute, Int> {
      return mapOf(
        StatusAttribute.STRENGTH to effortValues.strength,
        StatusAttribute.AGILITY to effortValues.agility,
        StatusAttribute.VITALITY to effortValues.vitality,
        StatusAttribute.INTELLIGENCE to effortValues.intelligence,
        StatusAttribute.DEXTERITY to effortValues.dexterity,
        StatusAttribute.WILLPOWER to effortValues.willpower
      )
    }

    private fun mapColor(color: MasterProto.Color): Color {
      return Color(color.r, color.g, color.b)
    }

    private fun mapBodyType(body: MasterProto.BodyType): BodyType {
      return when (body) {
        MasterProto.BodyType.BODY_M_1 -> BodyType.BODY_M_1
        MasterProto.BodyType.BODY_F_1 -> BodyType.BODY_F_1
        MasterProto.BodyType.UNRECOGNIZED -> throw GeneralMasterException("Unrecognized enum value in create master request")
      }
    }

    private fun mapFace(face: MasterProto.Face): Face {
      return when (face) {
        MasterProto.Face.FACE_1 -> Face.FACE_1
        MasterProto.Face.FACE_2 -> Face.FACE_2
        MasterProto.Face.FACE_3 -> Face.FACE_3
        MasterProto.Face.FACE_4 -> Face.FACE_4
        MasterProto.Face.FACE_5 -> Face.FACE_5
        MasterProto.Face.FACE_6 -> Face.FACE_6
        MasterProto.Face.FACE_7 -> Face.FACE_7
        MasterProto.Face.FACE_8 -> Face.FACE_8
        MasterProto.Face.FACE_9 -> Face.FACE_9
        MasterProto.Face.FACE_10 -> Face.FACE_10
        MasterProto.Face.UNRECOGNIZED -> throw GeneralMasterException("Unrecognized enum value in create master request")
      }
    }

    private fun mapHairstyle(hair: MasterProto.Hairstyle): Hairstyle {
      return when (hair) {
        MasterProto.Hairstyle.HAIR_1 -> Hairstyle.HAIR_1
        MasterProto.Hairstyle.HAIR_2 -> Hairstyle.HAIR_2
        MasterProto.Hairstyle.HAIR_3 -> Hairstyle.HAIR_3
        MasterProto.Hairstyle.HAIR_4 -> Hairstyle.HAIR_4
        MasterProto.Hairstyle.HAIR_5 -> Hairstyle.HAIR_5
        MasterProto.Hairstyle.HAIR_6 -> Hairstyle.HAIR_6
        MasterProto.Hairstyle.HAIR_7 -> Hairstyle.HAIR_7
        MasterProto.Hairstyle.HAIR_8 -> Hairstyle.HAIR_8
        MasterProto.Hairstyle.HAIR_9 -> Hairstyle.HAIR_9
        MasterProto.Hairstyle.HAIR_10 -> Hairstyle.HAIR_10
        MasterProto.Hairstyle.HAIR_11 -> Hairstyle.HAIR_11
        MasterProto.Hairstyle.HAIR_12 -> Hairstyle.HAIR_12
        MasterProto.Hairstyle.UNRECOGNIZED -> throw GeneralMasterException("Unrecognized enum value in create master request")
      }
    }
  }
}
