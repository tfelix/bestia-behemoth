package net.bestia.zone.prop.device

import net.bestia.bnet.proto.DeviceStateSmsgProto
import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.message.SMSG

/** A device as its owner sees it. [opened] when they have just clicked it, so their window opens. */
data class DeviceStateSMSG(
  val structureId: Long,
  val kind: StaticEntityKind,
  val view: DeviceView,
  val opened: Boolean,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val inputs = view.inputs.map { input ->
      DeviceStateSmsgProto.DeviceInput.newBuilder()
        .addAllAccepts(input.accepts.map { it.toInt() })
        .setItemId(input.itemId.toInt())
        .setAmount(input.amount)
        .setCapacity(input.capacity)
        .setUniqueId(input.uniqueId)
        .setTakeable(input.takeable)
        .apply { input.egg?.let(::setEgg) }
        .build()
    }
    val jobs = view.jobs.map { job ->
      DeviceStateSmsgProto.DeviceJob.newBuilder()
        .setItemId(job.itemId.toInt())
        .setDoneMillis(job.doneMillis.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
        .setTotalMillis(job.totalMillis.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
        .build()
    }
    val output = view.output.map { stack ->
      DeviceStateSmsgProto.DeviceStack.newBuilder().setItemId(stack.itemId.toInt()).setAmount(stack.amount).build()
    }

    val message = DeviceStateSmsgProto.DeviceStateSMSG.newBuilder()
      .setStructureId(structureId)
      .setKind(kind.name)
      .setOpened(opened)
      .addAllInputs(inputs)
      .addAllJobs(jobs)
      .addAllOutput(output)
      .setOutputCapacity(view.outputCapacity)
      .setPause(view.pause.wire)
      .build()

    return EnvelopeProto.Envelope.newBuilder().setDeviceState(message).build()
  }
}
