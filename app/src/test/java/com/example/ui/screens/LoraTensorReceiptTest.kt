package com.example.ui.screens

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoraTensorReceiptTest {
    @Test fun distinguishSkippedAndRuntimeWeightsFromLegacyCounts() {
        val rows = parseLoraTensorReceipt(JSONObject("""
            {"skipped_before_send":{"edit":"Cần ảnh"},
             "loras":[
               {"file":"omni","fully_applied":true,"native_tensor_counts":{"applied":448,"compatible":672,"runtime_expected":448}},
               {"file":"legacy","native_tensor_counts":{"compatible":64}}
             ]}
        """))
        assertEquals("not_sent", rows[0].status)
        assertEquals("Cần ảnh", rows[0].skipReason)
        assertEquals(448, rows[1].expectedCount)
        assertEquals(64, rows[2].expectedCount)
        assertNull(rows[2].fullyApplied)
        assertTrue(isConfirmedFullLoraApplication(true, true, 448, 672, 0, emptyList(), 0, 672, 448))
        assertFalse(isConfirmedFullLoraApplication(true, true, 447, 672, 0, emptyList(), 0, 672, 448))
    }
}
