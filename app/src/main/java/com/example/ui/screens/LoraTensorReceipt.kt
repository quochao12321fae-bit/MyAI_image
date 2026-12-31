package com.example.ui.screens

import org.json.JSONObject

internal data class LoraTensorReceiptRow(
    val fileName: String,
    val status: String,
    val appliedCount: Int,
    val expectedCount: Int,
    val skippedCount: Int,
    val totalCount: Int,
    val unmatchedCount: Int,
    val fullyApplied: Boolean?,
    val unmatchedNames: List<String>,
    val skipReason: String? = null
)

internal fun parseLoraTensorReceipt(receipt: JSONObject): List<LoraTensorReceiptRow> = buildList {
    receipt.optJSONObject("skipped_before_send")?.let { skipped ->
        for (file in skipped.keys()) {
            add(LoraTensorReceiptRow(file, "not_sent", 0, 0, 0, 0, 0, false, emptyList(), skipped.optString(file)))
        }
    }
    val entries = receipt.optJSONArray("loras") ?: return@buildList
    for (index in 0 until entries.length()) {
        val item = entries.optJSONObject(index) ?: continue
        val counts = item.optJSONObject("native_tensor_counts")
        val unmatched = item.optJSONArray("unmatched_tensor_names")
        val unmatchedNames = buildList {
            if (unmatched != null) {
                for (nameIndex in 0 until unmatched.length()) {
                    unmatched.optString(nameIndex).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }
        add(
            LoraTensorReceiptRow(
                fileName = item.optString("file", "LoRA không tên"),
                status = item.optString("native_tensor_status", "not_reported"),
                appliedCount = counts?.optInt("applied", 0) ?: 0,
                expectedCount = counts?.let { it.optInt("runtime_expected", it.optInt("compatible", 0)) } ?: 0,
                skippedCount = counts?.optInt("skipped", 0) ?: 0,
                totalCount = counts?.optInt("total", 0) ?: 0,
                unmatchedCount = counts?.optInt("unmatched", 0) ?: 0,
                fullyApplied = if (item.isNull("fully_applied")) null else item.optBoolean("fully_applied"),
                unmatchedNames = unmatchedNames
            )
        )
    }
}
