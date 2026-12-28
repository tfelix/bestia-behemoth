package net.bestia.zone.ecs.codec

import net.bestia.zone.ecs.core.DirtyFlag
import org.apache.fory.ThreadSafeFory
import org.apache.fory.config.Config
import org.apache.fory.context.ReadContext
import org.apache.fory.context.WriteContext
import org.apache.fory.exception.ForyException
import org.apache.fory.resolver.SharedRegistry
import org.apache.fory.Fory
import org.apache.fory.serializer.ImmutableSerializer
import org.apache.fory.serializer.Serializer
import org.apache.fory.serializer.SerializerFactory

/**
 * Any value a component may hold, as bytes and back, in Fory's Java format: both nodes run the same build, so no
 * schema is written. Refuses what means nothing on another node, on either side.
 */
object ValueCodec {

  /**
   * @throws EntityStaysException when [value] holds a value marked [NotHandedOver]
   * @throws IllegalArgumentException when [value] holds something else that cannot be handed to another node
   */
  fun encode(value: Any?): ByteArray {
    return try {
      FORY.serialize(value)
    } catch (e: ForyException) {
      throw unwrapped(e, "Value cannot be handed to another node")
    }
  }

  /** @throws IllegalArgumentException when the bytes name a class no node accepts, or are no value at all */
  fun decode(bytes: ByteArray): Any? {
    return try {
      FORY.deserialize(bytes)
    } catch (e: ForyException) {
      throw unwrapped(e, "Bytes from another node are no value")
    }
  }

  /** Fory wraps what a serializer throws: the reason is the first of ours in the chain. */
  private fun unwrapped(e: ForyException, what: String): RuntimeException {
    val causes = generateSequence<Throwable>(e) { it.cause }

    return causes.filterIsInstance<EntityStaysException>().firstOrNull()
      ?: causes.filterIsInstance<IllegalArgumentException>().firstOrNull()
      ?: IllegalArgumentException("$what: ${causes.last().message}", e)
  }

  private val FORY: ThreadSafeFory = Fory.builder()
    // Java format: one build on both ends, so no schema and no registration ids. Fory defaults to xlang.
    .withXlang(false)
    .withRefTracking(true)
    // Classes are not registered one by one: [CodecTypes.isAccepted] decides by name, when a class is first met.
    .requireClassRegistration(false)
    .suppressClassRegistrationWarnings(true)
    .withTypeChecker { _, className -> CodecTypes.isAccepted(className) }
    // Its own: by default every Fory in the JVM shares one, and a class another one accepted would pass here unasked.
    .withSharedRegistry(SharedRegistry())
    .withSerializerFactory(OwnSerializers)
    .buildThreadSafeFory()

  /** Safe, because the serializers below only pass the class on to Fory and never read a value as its type. */
  @Suppress("UNCHECKED_CAST")
  private fun asAny(type: Class<*>): Class<Any> {
    return type as Class<Any>
  }

  /** The classes whose instances are not taken apart field by field. */
  private object OwnSerializers : SerializerFactory {

    override fun createSerializer(resolver: org.apache.fory.resolver.TypeResolver, type: Class<*>): Serializer<*>? {
      if (type == DirtyFlag::class.java) return FreshDirtyFlag(resolver.config)
      if (!CodecTypes.isAccepted(type.name)) return Refused(resolver.config, type)
      // Kotlin's own objects, `EmptyMap` say, are collections and keep Fory's serializers.
      if (!CodecTypes.isStruct(type)) return null
      CodecTypes.markToStayOf(type)?.let { return Stays(resolver.config, type, it.reason) }

      return CodecTypes.singletonOf(type)?.let { Singleton(resolver.config, type, it) }
    }
  }

  /** A class no node accepts, met on either side. Fory's own check of names it reads does not cover every path. */
  private class Refused(config: Config, private val refused: Class<*>) : ImmutableSerializer<Any>(config, asAny(refused), false) {

    override fun write(context: WriteContext, value: Any) {
      throw IllegalArgumentException("${refused.name} cannot be handed to another node")
    }

    override fun read(context: ReadContext): Any {
      throw IllegalArgumentException("${refused.name} was sent by another node and is not a class a node accepts")
    }
  }

  /** A value that is state of its node: the entity that holds it stays there. */
  private class Stays(config: Config, private val stays: Class<*>, private val reason: String) :
    ImmutableSerializer<Any>(config, asAny(stays), false) {

    override fun write(context: WriteContext, value: Any) {
      throw EntityStaysException(stays, reason)
    }

    override fun read(context: ReadContext): Any {
      throw EntityStaysException(stays, reason)
    }
  }

  /** A dirty flag belongs to the store its component sits in: the copy gets a new one, set, like any new component. */
  private class FreshDirtyFlag(config: Config) : ImmutableSerializer<DirtyFlag>(config, DirtyFlag::class.java, false) {

    override fun write(context: WriteContext, value: DirtyFlag) {
      // Nothing to write: the reader makes its own.
    }

    override fun read(context: ReadContext): DirtyFlag {
      return DirtyFlag()
    }
  }

  /** A Kotlin `object`: there is one of it, so only its class is written and the reader's own instance is used. */
  private class Singleton(config: Config, type: Class<*>, private val instance: Any) :
    ImmutableSerializer<Any>(config, asAny(type), false) {

    override fun write(context: WriteContext, value: Any) {
      // Nothing to write: the reader makes its own.
    }

    override fun read(context: ReadContext): Any {
      return instance
    }
  }
}
