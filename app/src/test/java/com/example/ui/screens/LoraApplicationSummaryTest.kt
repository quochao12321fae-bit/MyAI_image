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
                unmatchedTensorNames = emptyList(),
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
                unmatchedTensorNames = emptyList(),
                skippedTensorCount = 0,
                totalTensorCount = 64
            )
        )
    }

    @Test
    fun anUnmatchedTensorNamePreventsFullApplicationEvenWhenItsCountIsZero() {
        assertFalse(
            isConfirmedFullLoraApplication(
                fullyApplied = true,
                applied = true,
                appliedTensorCount = 64,
                compatibleTensorCount = 64,
                unmatchedTensorCount = 0,
                unmatchedTensorNames = listOf("transformer_blocks.0.attn.to_q.lora_up"),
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
                unmatchedTensorNames = listOf("tensor.key"),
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
                unmatchedTensorNames = emptyList(),
                skippedTensorCount = 1,
                totalTensorCount = 65
            )
        )
    }
}
