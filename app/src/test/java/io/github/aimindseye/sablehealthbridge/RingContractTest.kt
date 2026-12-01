package io.github.aimindseye.sablehealthbridge

import org.junit.Assert.assertEquals
import org.junit.Test

class RingContractTest {
    @Test
    fun allCapabilityCombinations() {
        for (service in listOf(false, true)) {
            for (write in listOf(false, true)) {
                for (notify in listOf(false, true)) {
                    assertEquals(service && write && notify, RingContract.compatible(service, write, notify))
                }
            }
        }
    }
}
