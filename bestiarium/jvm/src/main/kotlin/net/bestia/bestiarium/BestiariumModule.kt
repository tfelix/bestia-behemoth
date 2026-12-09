package net.bestia.bestiarium

import com.dylibso.chicory.runtime.ExportFunction
import com.dylibso.chicory.runtime.Instance
import com.dylibso.chicory.wasm.Parser

/**
 * A Bestiarium WebAssembly module, for example the referee. It answers one JSON request with one JSON answer.
 *
 * A module keeps state between calls and is not thread-safe, so [call] lets one thread in at a time.
 */
class BestiariumModule(wasm: ByteArray) {
    private val instance: Instance = Instance.builder(Parser.parse(wasm)).build()
    private val alloc: ExportFunction = instance.export("alloc")
    private val dealloc: ExportFunction = instance.export("dealloc")
    private val callExport: ExportFunction = instance.export("call")

    @Synchronized
    fun call(request: String): String {
        val requestBytes = request.toByteArray()
        val requestAt = alloc.apply(requestBytes.size.toLong())[0].toInt()
        instance.memory().write(requestAt, requestBytes)

        val packed = callExport.apply(requestAt.toLong(), requestBytes.size.toLong())[0]
        dealloc.apply(requestAt.toLong(), requestBytes.size.toLong())

        val answerAt = (packed ushr ADDRESS_SHIFT).toInt()
        val answerLength = (packed and LENGTH_MASK).toInt()
        val answer = instance.memory().readBytes(answerAt, answerLength)
        dealloc.apply(answerAt.toLong(), answerLength.toLong())
        return String(answer)
    }

    private companion object {
        // `call` packs the answer's address into the high half of its result and the length into the low half.
        const val ADDRESS_SHIFT = 32
        const val LENGTH_MASK = 0xFFFF_FFFFL
    }
}
