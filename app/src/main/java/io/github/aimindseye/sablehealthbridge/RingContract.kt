package io.github.aimindseye.sablehealthbridge

import java.util.UUID

/** R02 stock service contract, not a firmware or command interface. */
internal object RingContract {
    const val ADVERTISED_NAME = "R02_F103"
    val service: UUID = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e")
    val command: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    val notify: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")

    fun compatible(
        foundService: Boolean,
        writable: Boolean,
        notifiable: Boolean,
    ): Boolean = foundService && writable && notifiable
}
