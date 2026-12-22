package net.bestia.zone.message

/**
 * An [IoMessageHandler] whose rare message may take seconds, such as a login. It gets threads of its own, so it
 * holds up nobody else's item use or chat.
 */
interface SlowIoMessageHandler<T : CMSG> : IoMessageHandler<T>
