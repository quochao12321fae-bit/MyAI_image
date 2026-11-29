package com.example.ai

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Direct-only edition. Legacy saved settings cannot turn an unavailable analyzer on. */
object PromptRouteSettings {
    private val alwaysDirect = MutableStateFlow(true)
    fun observe(context: Context): StateFlow<Boolean> = alwaysDirect
    fun isDirect(context: Context): Boolean = true
    fun setDirect(context: Context, direct: Boolean) { alwaysDirect.value = true }
}
