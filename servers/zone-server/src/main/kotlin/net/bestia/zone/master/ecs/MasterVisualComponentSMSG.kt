package net.bestia.zone.master.ecs

import net.bestia.protocol.MasterProto
import net.bestia.protocol.MasterVisualComponentSMSGProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.message.EntitySMSG
import java.awt.Color

data class MasterVisualComponentSMSG(
  override val entityId: Long,
  val name: String,
  val skinColor: Color,
  val hairColor: Color,
  val face: Face,
  val body: BodyType,
  val hair: Hairstyle
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val skinColorProto = MasterProto.Color.newBuilder()
      .setR(skinColor.red)
      .setG(skinColor.green)
      .setB(skinColor.blue)
      .build()

    val hairColorProto = MasterProto.Color.newBuilder()
      .setR(hairColor.red)
      .setG(hairColor.green)
      .setB(hairColor.blue)
      .build()

    val masterVisualComponent = MasterVisualComponentSMSGProto.MasterVisualComponentSMSG.newBuilder()
      .setName(name)
      .setSkinColor(skinColorProto)
      .setHairColor(hairColorProto)
      .setFace(mapFace(face))
      .setBody(mapBodyType(body))
      .setHair(mapHairstyle(hair))
      .build()

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setMasterVisual(masterVisualComponent))
  }

  private fun mapBodyType(bodyType: BodyType): MasterProto.BodyType {
    return when (bodyType) {
      BodyType.BODY_M_1 -> MasterProto.BodyType.BODY_M_1
      BodyType.BODY_F_1 -> MasterProto.BodyType.BODY_F_1
    }
  }

  private fun mapFace(face: Face): MasterProto.Face {
    return when (face) {
      Face.FACE_1 -> MasterProto.Face.FACE_1
      Face.FACE_2 -> MasterProto.Face.FACE_2
      Face.FACE_3 -> MasterProto.Face.FACE_3
      Face.FACE_4 -> MasterProto.Face.FACE_4
      Face.FACE_5 -> MasterProto.Face.FACE_5
      Face.FACE_6 -> MasterProto.Face.FACE_6
      Face.FACE_7 -> MasterProto.Face.FACE_7
      Face.FACE_8 -> MasterProto.Face.FACE_8
      Face.FACE_9 -> MasterProto.Face.FACE_9
      Face.FACE_10 -> MasterProto.Face.FACE_10
    }
  }

  private fun mapHairstyle(hair: Hairstyle): MasterProto.Hairstyle {
    return when (hair) {
      Hairstyle.HAIR_1 -> MasterProto.Hairstyle.HAIR_1
      Hairstyle.HAIR_2 -> MasterProto.Hairstyle.HAIR_2
      Hairstyle.HAIR_3 -> MasterProto.Hairstyle.HAIR_3
      Hairstyle.HAIR_4 -> MasterProto.Hairstyle.HAIR_4
      Hairstyle.HAIR_5 -> MasterProto.Hairstyle.HAIR_5
      Hairstyle.HAIR_6 -> MasterProto.Hairstyle.HAIR_6
      Hairstyle.HAIR_7 -> MasterProto.Hairstyle.HAIR_7
      Hairstyle.HAIR_8 -> MasterProto.Hairstyle.HAIR_8
      Hairstyle.HAIR_9 -> MasterProto.Hairstyle.HAIR_9
      Hairstyle.HAIR_10 -> MasterProto.Hairstyle.HAIR_10
      Hairstyle.HAIR_11 -> MasterProto.Hairstyle.HAIR_11
      Hairstyle.HAIR_12 -> MasterProto.Hairstyle.HAIR_12
    }
  }
}