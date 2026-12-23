package com.example.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoraApplicationSummaryTest {
    @Test
    fun fullApplicationRequiresEveryNativeConditionToAgree() {
        assertTrue(
            isConfirmedFullLoraApplication(
                fullyApplied = true,
                applied = true,
                appliedTensorCount = 64,
                compatibleTensorCount = 64,
                unmatchedTensorCount = 0,
                skippedTensorCount = 0,
                totalTensorCount = 64
            )
        )
    }

    @Test
    fun equalAppliedAndCompatibleCountsDoNotOverrideFalseFullyAppliedFlag() {
        assertFalse(
            isConfirmedFullLoraApplication(
                fullyApplied = false,
                applied = true,
                appliedTensorCount = 64,
                compatibleTensorCount = 64,
                unmatchedTensorCount = 0,
                skippedTensorCount = 0,
                totalTensorCount = 64
            )
        )
    }

    @Test
    fun skippedOrUnmatchedTensorsPreventFullApplication() {
        assertFalse(
            isConfirmedFullLoraApplication(
                fullyApplied = true,
                applied = true,
                appliedTensorCount = 64,
                compatibleTensorCount = 64,
                unmatchedTensorCount = 1,
                skippedTensorCount = 0,
                totalTensorCount = 64
            )
        )
        assertFalse(
            isConfirmedFullLoraApplication(
                fullyApplied = true,
                applied = true,
                appliedTensorCount = 64,
                compatibleTensorCount = 64,
                unmatchedTensorCount = 0,
                skippedTensorCount = 1,
                totalTensorCount = 65
            )
        )
    }
}
