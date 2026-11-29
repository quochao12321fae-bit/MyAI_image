package com.example

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.datalocal.AppPreferencesManager
import com.example.datalocal.MyAiDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Progress counts verified critical startup steps; it is NOT an ETA. */
data class MyAiStartupState(
    val completedSteps: Int = 0,
    val totalSteps: Int = 3,
    val message: String = "Đang khởi tạo ứng dụng...",
    val ready: Boolean = false,
    val error: String? = null
) {
    val fraction: Float get() = (completedSteps.toFloat() / totalSteps).coerceIn(0f, 1f)
}

class StartupViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(MyAiStartupState())
    val state: StateFlow<MyAiStartupState> = _state.asStateFlow()

    init { start() }

    fun retry() = start()

    private fun start() {
        if (_state.value.error == null && _state.value.completedSteps in 1..2) return
        viewModelScope.launch {
            _state.value = MyAiStartupState()
            val context = getApplication<Application>().applicationContext
            try {
                withContext(Dispatchers.IO) {
                    // A real DataStore read (not a timer or an arbitrary visual delay).
                    AppPreferencesManager(context).settingsFlow.first()
                }
                _state.value = MyAiStartupState(1, message = "Đang kiểm tra cơ sở dữ liệu...")
                withContext(Dispatchers.IO) {
                    // Opens/migrates Room; will fail rather than destroying user history.
                    MyAiDatabase.getInstance(context).openHelper.writableDatabase.query("SELECT 1").use { it.moveToFirst() }
                }
                _state.value = MyAiStartupState(2, message = "Đang kiểm tra dữ liệu model...")
                withContext(Dispatchers.IO) {
                    // Startup does NOT load models, start NPU or require QNN libraries.
                    val root = File(context.filesDir, "models")
                    if (root.exists() && !root.isDirectory) {
                        throw IllegalStateException("Đường dẫn lưu model không phải thư mục")
                    }
                    if (!root.exists() && !root.mkdirs()) throw IllegalStateException("Không tạo được thư mục model")
                }
                _state.value = MyAiStartupState(3, message = "Sẵn sàng", ready = true)
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    message = "Khởi động không thành công",
                    error = e.message ?: e.javaClass.simpleName
                )
            }
        }
    }
}
