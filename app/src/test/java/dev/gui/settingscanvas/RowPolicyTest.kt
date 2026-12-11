package dev.gui.settingscanvas

import org.junit.Assert.*
import org.junit.Test

class RowPolicyTest {
    @Test fun emptyCategoryCollapses() {
        assertTrue(RowPolicy.empty("", "", false, true))
        assertFalse(RowPolicy.style("", "", true))
    }
    @Test fun invisibleSeparatorCannotBecomeCard() {
        assertTrue(RowPolicy.empty(" ", "", false, false))
        assertFalse(RowPolicy.style(" ", "", false))
    }
    @Test fun namedCategoryKeepsItsNativeLabel() {
        assertFalse(RowPolicy.empty("Connections", "Connections", false, true))
        assertFalse(RowPolicy.style("Connections", "Connections", true))
    }
    @Test fun nativeOptionIsNeverCollapsedBecauseItIsDisabled() {
        assertFalse(RowPolicy.empty("Network", "", false, false))
        assertTrue(RowPolicy.style("Network", "", false))
    }
    @Test fun lateBoundTitleStillProducesCard() {
        assertFalse(RowPolicy.empty("", "Storage", false, false))
        assertTrue(RowPolicy.style("", "Storage", false))
    }
    @Test fun customClickableWidgetIsNotDiscarded() {
        assertFalse(RowPolicy.empty("", "", true, false))
        assertFalse(RowPolicy.style("", "", false))
    }
}
