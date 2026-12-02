package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test

class RingHistoryProtocolTest {
    @Test
    fun protocolFixtures() {
        ProtocolCases.cases().forEach { (name, run) ->
            try {
                run()
            } catch (error: Exception) {
                throw AssertionError(name, error)
            }
        }
    }
}
