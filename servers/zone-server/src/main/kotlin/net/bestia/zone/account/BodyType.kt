package net.bestia.zone.account

/** The faces and hairstyles are the ones the client has a model of for this body. */
enum class BodyType(
  val faces: Set<Face>,
  val hairstyles: Set<Hairstyle>
) {
  BODY_M_1(
    faces = setOf(Face.FACE_1),
    hairstyles = setOf(Hairstyle.HAIR_1, Hairstyle.HAIR_2)
  ),
  BODY_F_1(
    faces = setOf(Face.FACE_1),
    hairstyles = setOf(Hairstyle.HAIR_1, Hairstyle.HAIR_2)
  )
}
