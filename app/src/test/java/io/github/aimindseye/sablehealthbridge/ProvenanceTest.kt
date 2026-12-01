package io.github.aimindseye.sablehealthbridge

import org.junit.Assert.assertEquals
import org.junit.Test

class ProvenanceTest {
    @Test
    fun deviceEvidence() {
        assertEquals("Fitbit Air", Provenance.device("Fitbit", "Air"))
        assertEquals("Galaxy Watch Ultra", Provenance.device("Samsung", "Galaxy Watch Ultra"))
        assertEquals("Galaxy Watch 7", Provenance.device("Samsung", "Galaxy Watch7"))
        assertEquals("COLMI R02", Provenance.device("COLMI", "R02"))
        assertEquals("Fitbit - model unverified", Provenance.device("Fitbit", "secret"))
        assertEquals("Samsung - model unverified", Provenance.device("Samsung", null))
        assertEquals("COLMI - model unverified", Provenance.device("COLMI", null))
        assertEquals("MISSING", Provenance.device(null, null))
        assertEquals("UNKNOWN", Provenance.device("Other", "Galaxy Watch Ultra"))
    }

    @Test
    fun writerAndCategories() {
        assertEquals("Google Health", Provenance.writer("com.fitbit.FitbitMobile"))
        assertEquals("Google Health", Provenance.writer("com.google.fitbit"))
        assertEquals("Samsung Health", Provenance.writer("com.sec.android.app.shealth"))
        assertEquals("Sable Health Bridge", Provenance.writer("io.github.aimindseye.sablehealthbridge"))
        assertEquals("Gadgetbridge", Provenance.writer("nodomain.freeyourgadget.gadgetbridge"))
        assertEquals("Gadgetbridge", Provenance.writer("com.espruino.gadgetbridge.banglejs"))
        assertEquals("MISSING", Provenance.writer(null))
        assertEquals("MISSING", Provenance.writer(""))
        assertEquals("OTHER", Provenance.writer("private-package"))
        assertEquals("WATCH", Provenance.category("WATCH", setOf("WATCH")))
        assertEquals("MISSING", Provenance.category(null, emptySet()))
        assertEquals("MISSING", Provenance.category(" ", emptySet()))
        assertEquals("OTHER", Provenance.category("private", emptySet()))
    }
}
