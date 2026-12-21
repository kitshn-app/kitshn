package de.kitshn.version

import de.kitshn.version.TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY
import de.kitshn.version.TandoorServerVersionCompatibilityState.INCOMPATIBLE
import de.kitshn.version.TandoorServerVersionCompatibilityState.MIXED_COMPATIBILITY
import de.kitshn.version.TandoorServerVersionCompatibilityState.UNKNOWN
import kotlin.test.Test
import kotlin.test.assertEquals

class TandoorServerVersionCompatibilityTest {

    private fun stateOf(version: String) =
        TandoorServerVersionCompatibility.getCompatibilityStateOfVersion(version)

    @Test
    fun knownVersionsUseTheMatrix() {
        assertEquals(INCOMPATIBLE, stateOf("2.0.0"))
        assertEquals(FULL_COMPATIBILITY, stateOf("2.5.2"))
        assertEquals(MIXED_COMPATIBILITY, stateOf("2.6.4"))
    }

    @Test
    fun unknownPatchFallsBackToClosestLowerPatch() {
        assertEquals(FULL_COMPATIBILITY, stateOf("2.4.9"))
        assertEquals(FULL_COMPATIBILITY, stateOf("2.5.7"))
        assertEquals(MIXED_COMPATIBILITY, stateOf("2.6.15"))
    }

    @Test
    fun unknownMinorFallsBackToPreviousMinor() {
        // independent of the patch number of the unknown version
        assertEquals(MIXED_COMPATIBILITY, stateOf("2.7.0"))
        assertEquals(MIXED_COMPATIBILITY, stateOf("2.7.1"))
        assertEquals(MIXED_COMPATIBILITY, stateOf("2.7.12"))
    }

    @Test
    fun unknownMajorIsUnknown() {
        assertEquals(UNKNOWN, stateOf("1.5.0"))
        assertEquals(UNKNOWN, stateOf("3.0.0"))
        assertEquals(UNKNOWN, stateOf("3.2.1"))
    }

    @Test
    fun malformedVersionsAreUnknown() {
        assertEquals(UNKNOWN, stateOf(""))
        assertEquals(UNKNOWN, stateOf("2.5"))
        assertEquals(UNKNOWN, stateOf("2.5.0.1"))
        assertEquals(UNKNOWN, stateOf("2.5.0-beta"))
        assertEquals(UNKNOWN, stateOf("nightly"))
    }

    @Test
    fun labelIsDerivedFromName() {
        assertEquals("2.5.0", TandoorServerVersionCompatibility.V2_5_0.getLabel())
    }
}
