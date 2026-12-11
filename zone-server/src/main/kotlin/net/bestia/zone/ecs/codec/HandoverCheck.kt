package net.bestia.zone.ecs.codec

import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.WildcardType

/**
 * Says, from the declared types alone, whether [ComponentCodec] can carry every value a class may hold. So a
 * field that cannot cross to another node is found when it is written, not when the first entity crosses.
 */
object HandoverCheck {

  /** Empty when every field of [type], and all they hold, can be carried. Otherwise one line per obstacle. */
  fun problemsOf(type: Class<*>): List<String> {
    val problems = ArrayList<String>()
    checkFields(type, type.simpleName, hashSetOf(type), problems)

    return problems
  }

  private fun check(type: Type, path: String, seen: MutableSet<Class<*>>, problems: MutableList<String>) {
    when (type) {
      is Class<*> -> checkClass(type, path, seen, problems)
      is ParameterizedType -> checkParameterized(type, path, seen, problems)
      is WildcardType -> check(type.upperBounds.first(), path, seen, problems)
      else -> problems.add("$path: its type $type is only known while the game runs")
    }
  }

  private fun checkClass(type: Class<*>, path: String, seen: MutableSet<Class<*>>, problems: MutableList<String>) {
    when {
      type.isPrimitive || type.isEnum || type in CodecTypes.scalars -> Unit
      isCollection(type) -> problems.add("$path: ${type.simpleName} does not say what it holds")
      CodecTypes.isStruct(type) -> checkStruct(type, path, seen, problems)
      else -> problems.add("$path: ${type.name} is not carried between nodes")
    }
  }

  private fun checkParameterized(type: ParameterizedType, path: String, seen: MutableSet<Class<*>>, problems: MutableList<String>) {
    val raw = type.rawType as Class<*>
    if (!isCollection(raw)) {
      checkClass(raw, path, seen, problems)
      return
    }

    // The reader builds a collection through its empty constructor; without one the field cannot take it.
    if (!raw.isInterface && CodecTypes.emptyCollectionOf(raw.name) == null) {
      problems.add("$path: ${raw.simpleName} cannot be built empty")
    }
    type.actualTypeArguments.forEach { check(it, "$path<>", seen, problems) }
  }

  private fun checkStruct(type: Class<*>, path: String, seen: MutableSet<Class<*>>, problems: MutableList<String>) {
    // Seen before: either checked already, or being checked further up, where its problems are reported.
    if (!seen.add(type) || CodecTypes.singletonOf(type) != null) return
    // Decided: a value of this class keeps its entity at home, which is no obstacle for the others.
    if (CodecTypes.markToStayOf(type) != null) return

    if (type.isInterface || Modifier.isAbstract(type.modifiers)) {
      val travelling = travellingImplementationsOf(type)
      if (travelling == null) {
        problems.add("$path: ${type.name} is open, so what it holds cannot be known")
        return
      }
      travelling.forEach { checkStruct(it, "$path as ${it.simpleName}", seen, problems) }
      return
    }

    checkFields(type, path, seen, problems)
  }

  private fun checkFields(type: Class<*>, path: String, seen: MutableSet<Class<*>>, problems: MutableList<String>) {
    CodecTypes.fieldsOf(type).forEach { check(it.genericType, "$path.${it.name}", seen, problems) }
  }

  private fun travellingImplementationsOf(type: Class<*>): List<Class<*>>? {
    if (type.isSealed) return type.permittedSubclasses.toList()

    return type.getAnnotation(HandedOverAs::class.java)?.implementations?.map { it.java }
  }

  private fun isCollection(type: Class<*>): Boolean {
    return Collection::class.java.isAssignableFrom(type) || Map::class.java.isAssignableFrom(type)
  }
}
