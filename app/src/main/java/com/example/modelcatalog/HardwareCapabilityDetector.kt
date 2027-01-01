package com.example.modelcatalog

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

class HardwareCapabilityDetector(private val context: Context) {

    @Volatile
    var localDreamBackendPort: Int = 8081

    fun inspectDevice(
        localDreamHost: String = "127.0.0.1",
        localDreamPort: Int = localDreamBackendPort,
        probeLocalPort: Boolean = true
    ): HardwareProfile {
        val socManufacturer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER.takeIf { it.isNotBlank() && it != Build.UNKNOWN } ?: Build.MANUFACTURER
        } else {
            Build.MANUFACTURER
        }

        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN } ?: Build.HARDWARE
        } else {
            Build.HARDWARE
        }

        val board = Build.BOARD ?: "unknown"
        val cpuInfo = readProcCpuInfo()
        val combinedHardwareString = "$socManufacturer $socModel $board ${Build.HARDWARE} ${Build.PRODUCT} ${Build.FINGERPRINT} $cpuInfo".uppercase()

        val isEmulator = combinedHardwareString.contains("RANCHU") ||
            combinedHardwareString.contains("GOLDFISH") ||
            combinedHardwareString.contains("SDK_GPHONE") ||
            combinedHardwareString.contains("EMULATOR") ||
            combinedHardwareString.contains("QEMU") ||
            Build.FINGERPRINT.startsWith("generic")

        val qualcommPrefixes = listOf(
            "SM", "QCS", "QCM", "CQ", "IPQ", "SXR", "AIC", "SSG",
            "SC", "SA", "SDM", "MSM", "QRB", "X1E", "X1P"
        )
        val isQualcomm = !isEmulator && (
            qualcommPrefixes.any { socModel.uppercase().startsWith(it) } ||
                combinedHardwareString.contains("QUALCOMM") ||
                combinedHardwareString.contains("QTI") ||
                combinedHardwareString.contains("SNAPDRAGON")
            )

        val normalizedSocModel = socModel.trim().uppercase().substringBefore("-").substringBefore("_")
        val snapdragonTier = if (isEmulator) 0 else detectSnapdragonTier(socModel.uppercase(), combinedHardwareString)
        val isSm8750OrNewer = !isEmulator && ModelCatalogRegistry.isDitSupportedSoc(socModel)
        val chipsetSuffix = if (isEmulator) null else ModelCatalogRegistry.getChipsetSuffix(socModel)

        val hexagonVersion = when (snapdragonTier) {
            3 -> when (normalizedSocModel) {
                "SM8850" -> "Hexagon NPU V81 (Snapdragon 8 Elite Gen 5 SM8850)"
                "SM8750" -> "Hexagon NPU V79 (Snapdragon 8 Elite SM8750)"
                "SM8950", "SM8975" -> "Hexagon NPU V85 (chưa hỗ trợ trong bản này)"
                "SM8650" -> "Hexagon NPU V75 (Snapdragon 8 Gen 3 SM8650)"
                else -> "Hexagon NPU (chưa xác định kiến trúc)"
            }
            2 -> "Hexagon NPU V73 (Snapdragon 8 Gen 2 SM8550)"
            1 -> "Hexagon NPU V68 / V69 (Snapdragon 888 / 8 Gen 1)"
            else -> if (isQualcomm) "Hexagon DSP (QNN min)" else "Không có Hexagon NPU"
        }

        val qnnPaths = listOf(
            "/vendor/lib64/libQnnHtp.so",
            "/system/vendor/lib64/libQnnHtp.so",
            "/vendor/lib64/libQnnSystem.so"
        )
        val openClPaths = listOf(
            "/vendor/lib64/libOpenCL.so",
            "/system/vendor/lib64/libOpenCL.so",
            "/system/lib64/libOpenCL.so"
        )

        val hasSystemQnn = !isEmulator && qnnPaths.any { File(it).exists() }
        val hasSystemOpenCl = openClPaths.any { File(it).exists() }
        val hasVulkanFeature = context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)

        // Check actual Local Dream native binaries inside nativeLibraryDir, runtime_libs, and assets
        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir ?: "")
        val runtimeLibsDir = File(context.filesDir, "runtime_libs")
        val hasNativeCoreExecutable = File(nativeLibDir, "libstable_diffusion_core.so").exists() ||
            File(runtimeLibsDir, "libstable_diffusion_core.so").exists()
        // Some Android configurations do not extract APK libs to nativeLibraryDir.
        // A binary present only inside an APK is PACKAGED but is NOT executable by ProcessBuilder.
        val hasCoreInApk = bundledNativeLibraryInApk("libstable_diffusion_core.so")
        val hasDitEngineExecutable = File(nativeLibDir, "libdit_engine.so").exists() ||
            File(runtimeLibsDir, "libdit_engine.so").exists()
        val assetQnnLibs = runCatching { context.assets.list("qnnlibs")?.toList().orEmpty() }.getOrDefault(emptyList())
        val assetCvtBase = runCatching { context.assets.list("cvtbase")?.toList().orEmpty() }.getOrDefault(emptyList())
        val hasCvtBaseAssets = assetCvtBase.containsAll(
            listOf("clip_skip_1.mnn", "clip_skip_2.mnn", "tokenizer.json", "unet.mnn", "vae_decoder.mnn", "vae_encoder.mnn")
        )
        val hasAppBundledMnnJni = hasNativeCoreExecutable || File(nativeLibDir, "libMNN.so").exists() || canLoadNativeLibrary("MNN")
        val hasAppBundledQnnJni = File(nativeLibDir, "libQnnHtp.so").exists() ||
            File(runtimeLibsDir, "libQnnHtp.so").exists() ||
            assetQnnLibs.contains("libQnnHtp.so") ||
            canLoadNativeLibrary("QnnHtp")

        val isHttpServerUp = if (probeLocalPort) isLocalPortOpen(localDreamHost, localDreamPort) else false

        // Memory inspection via ActivityManager with /proc/meminfo fallback
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        val procMem = readProcMemInfoMb()
        val rawTotalMb = if (memoryInfo.totalMem > 0L) {
            memoryInfo.totalMem / (1024L * 1024L)
        } else {
            procMem.first
        }
        val rawAvailMb = if (memoryInfo.availMem > 0L) {
            memoryInfo.availMem / (1024L * 1024L)
        } else {
            procMem.second
        }
        val totalRamMb = rawTotalMb.coerceAtLeast(1024L)
        val availRamMb = rawAvailMb.coerceAtLeast(256L)

        // Storage inspection via StatFs
        val statFs = StatFs(context.filesDir.absolutePath)
        val totalStorageMb = (statFs.totalBytes / (1024L * 1024L)).coerceAtLeast(256L)
        val freeStorageMb = (statFs.availableBytes / (1024L * 1024L)).coerceAtLeast(16L)

        // Battery & thermal inspection
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: 85
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: 100
        val batteryPercent = if (level >= 0 && scale > 0) (level * 100) / scale else 85
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 310) ?: 310
        val batteryTempCelsius = tempTenths / 10f

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
            powerManager.currentThermalStatus
        } else {
            PowerManager.THERMAL_STATUS_NONE
        }

        val thermalLabel = when (thermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "Bình thường (${String.format("%.1f", batteryTempCelsius)}°C)"
            PowerManager.THERMAL_STATUS_LIGHT -> "Ấm nhẹ (${String.format("%.1f", batteryTempCelsius)}°C)"
            PowerManager.THERMAL_STATUS_MODERATE -> "Ấm vừa (${String.format("%.1f", batteryTempCelsius)}°C)"
            PowerManager.THERMAL_STATUS_SEVERE -> "Quá nhiệt (${String.format("%.1f", batteryTempCelsius)}°C)"
            else -> "Ổn định (${String.format("%.1f", batteryTempCelsius)}°C)"
        }
        val isThermalThrottling = thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE || batteryTempCelsius >= 43.5f
        val osArch = System.getProperty("os.arch")?.lowercase().orEmpty()
        val rawAbi = Build.SUPPORTED_ABIS?.firstOrNull()
        val abi = if (rawAbi == null || (rawAbi == "armeabi-v7a" && (osArch.contains("64") || osArch.contains("aarch64")))) {
            "arm64-v8a"
        } else {
            rawAbi
        }
        val supportedAbis = (Build.SUPPORTED_ABIS?.toList().orEmpty() + abi).distinct()
        val isArm64 = supportedAbis.any { it.contains("arm64") || it.contains("aarch64") } ||
            osArch.contains("aarch64") || osArch.contains("arm64")

        return HardwareProfile(
            socManufacturer = socManufacturer,
            socModel = socModel,
            boardPlatform = board,
            cpuAbi = abi,
            supportedAbis = supportedAbis,
            isArm64Supported = isArm64,
            isEmulator = isEmulator,
            isQualcommSnapdragon = isQualcomm,
            snapdragonGenerationTier = snapdragonTier,
            isSm8750OrNewer = isSm8750OrNewer,
            chipsetSuffix = chipsetSuffix,
            hexagonNpuVersion = hexagonVersion,
            hasSystemQnnHtpSo = hasSystemQnn,
            hasSystemOpenClSo = hasSystemOpenCl,
            hasSystemVulkanFeature = hasVulkanFeature,
            hasNativeCoreExecutable = hasNativeCoreExecutable,
            hasNativeCorePackaged = hasCoreInApk,
            hasDitEngineExecutable = hasDitEngineExecutable,
            hasAppBundledMnnJni = hasAppBundledMnnJni,
            hasAppBundledQnnJni = hasAppBundledQnnJni,
            hasCvtBaseAssets = hasCvtBaseAssets,
            isLocalDreamHttpServerReachable = isHttpServerUp,
            localDreamHttpEndpoint = "http://$localDreamHost:$localDreamPort",
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            isLowMemoryState = memoryInfo.lowMemory,
            totalStorageMb = totalStorageMb,
            freeStorageMb = freeStorageMb,
            batteryPercent = batteryPercent,
            batteryTempCelsius = batteryTempCelsius,
            thermalStatusLabel = thermalLabel,
            isThermalThrottling = isThermalThrottling
        )
    }

    fun evaluateModelCompatibility(
        model: AiModelSpec,
        hardware: HardwareProfile,
        hasVerifiedWeightsOnDisk: Boolean = false
    ): ModelEvaluationResult {
        if (model.id == ModelCatalogRegistry.ID_WAI15_QNN &&
            hardware.socModel.trim().uppercase().substringBefore('-').substringBefore('_') !in setOf("SM8850", "SM8850P")) {
            return ModelEvaluationResult(
                spec = model, compatibilityStatus = ModelCompatibilityStatus.UNSUPPORTED_ON_DEVICE,
                activeOrRecommendedBackend = ComputeBackend.NONE,
                compatibilityReason = "Gói WAI v15 này chỉ dành cho Snapdragon 8 Elite Gen 5 (SM8850).",
                readinessMatrix = ModelReadinessMatrix(false, false, false, false, false)
            )
        }
        val checkpointLora = CustomCheckpoints.family(model.id) in
            setOf(ModelCatalogRegistry.ID_ABSOLUTE_LORA, ModelCatalogRegistry.ID_CYBER_XL_LORA)
        if (model.version == OpenModelProfile.FORMAT || checkpointLora) {
            if (CustomCheckpoints.requiresHtp(model.id) && !hardware.isSm8750OrNewer) {
                return ModelEvaluationResult(
                    spec = model, compatibilityStatus = ModelCompatibilityStatus.UNSUPPORTED_ON_DEVICE,
                    activeOrRecommendedBackend = ComputeBackend.NONE,
                    compatibilityReason = "Bản LoRA này cần Hexagon NPU SM8750 hoặc SM8850. Không hỗ trợ chạy hoàn toàn trên CPU.",
                    readinessMatrix = ModelReadinessMatrix(false, false, false, false, false)
                )
            }
            val backend = model.supportedBackends.single()
            val ready = hardware.isArm64Supported && hardware.hasNativeCoreExecutable && hardware.hasDitEngineExecutable
            return ModelEvaluationResult(
                spec = model,
                compatibilityStatus = if (ready) ModelCompatibilityStatus.EXPERIMENTAL else ModelCompatibilityStatus.MISSING_RUNTIME,
                activeOrRecommendedBackend = if (ready) backend else ComputeBackend.NONE,
                compatibilityReason = if (ready) "Engine sẽ kiểm tra trọng số khi nạp trên ${backend.shortLabel}."
                    else "Thiếu core ARM64 hoặc thư viện dit_engine.",
                readinessMatrix = ModelReadinessMatrix(checkpointLora,
                    !checkpointLora || hasVerifiedWeightsOnDisk || hardware.freeStorageMb >= model.downloadSizeBytes / 1048576L,
                    ready && hasVerifiedWeightsOnDisk,
                    ready && backend == ComputeBackend.GGML_CPU, ready && backend == ComputeBackend.QNN_HTP_NPU)
            )
        }
        val fallbackId = ModelCatalogRegistry.ID_ABSOLUTE_REALITY_CPU
        val fallbackReason = "Gợi ý model MNN CPU/GPU ('Absolute Reality (CPU/GPU)') không yêu cầu NPU Qualcomm."

        val requiredStorageMb = model.downloadSizeBytes / (1024L * 1024L)
        val hasValidUrl = model.downloadPackageUrl.startsWith("https://", ignoreCase = true)

        val isCpuMnnModel = model.localDreamBackendType == "sd15cpu" || model.localDreamBackendType == "sdxlmnn"
        val isDitModel = model.requiresSm8750ForDit
        val isQnnNpuModel = model.requiresVerifiedQnnContextBinary && !isDitModel

        // Distinguish between:
        // - Runtime binary present on disk (hasNativeCoreExecutable / hasDitEngineExecutable) -> Ready to start on-demand
        // - Runtime already running on port 8081 (isLocalDreamHttpServerReachable) -> Running
        // - Neither -> Runtime not installed yet
        val hasRequiredRuntime = when {
            hardware.isLocalDreamHttpServerReachable -> true
            // A matching Local Dream runtime is the authority; SoC tier is advisory only.
            isDitModel -> hardware.hasNativeCoreExecutable && hardware.hasDitEngineExecutable
            isQnnNpuModel -> hardware.hasNativeCoreExecutable &&
                (hardware.hasSystemQnnHtpSo || hardware.hasAppBundledQnnJni)
            isCpuMnnModel -> hardware.hasNativeCoreExecutable || hardware.hasAppBundledMnnJni
            else -> hardware.hasNativeCoreExecutable
        }

        // minRamMb is advisory metadata; do not block models before Local Dream tries loading.
        val storageOk = hasVerifiedWeightsOnDisk || hardware.freeStorageMb >= requiredStorageMb
        val canRunCpuGpu = isCpuMnnModel && (hardware.hasNativeCoreExecutable || hardware.hasAppBundledMnnJni || hardware.isLocalDreamHttpServerReachable)
        val canRunNpu = (isQnnNpuModel || isDitModel) &&
            (hardware.hasNativeCoreExecutable || hardware.isLocalDreamHttpServerReachable)

        val readinessMatrix = ModelReadinessMatrix(
            canDownload = hasValidUrl,
            canInstall = storageOk && hardware.isArm64Supported,
            canLoadModel = hasVerifiedWeightsOnDisk && hasRequiredRuntime,
            canRunOnCpuGpu = canRunCpuGpu,
            canRunOnNpu = canRunNpu
        )

        // DiT availability is decided by the real runtime binaries below; FLUX.3
        // uses its own model kind and never aliases the FLUX.2 Klein kind.

        // 1. Check ABI compatibility
        if (!hardware.isArm64Supported && !hardware.isLocalDreamHttpServerReachable) {
            return ModelEvaluationResult(
                spec = model,
                compatibilityStatus = ModelCompatibilityStatus.INCOMPATIBLE_ABI,
                activeOrRecommendedBackend = ComputeBackend.NONE,
                compatibilityReason = "Sai ABI (${hardware.cpuAbi}, yêu cầu arm64-v8a).",
                runtimeFailureReason = RuntimeFailureReason.INCOMPATIBLE_ABI,
                readinessMatrix = readinessMatrix,
                recommendedAlternativeModelId = fallbackId,
                recommendedAlternativeReason = fallbackReason
            )
        }

        // Hardware generation is advisory; allow the matching Local Dream runtime to attempt the model.

        // Do not incorrectly say "missing C++" if the APK contains core but Android did not extract it.
        if (!hardware.hasNativeCoreExecutable && hardware.hasNativeCorePackaged &&
            !hardware.isLocalDreamHttpServerReachable) {
            return ModelEvaluationResult(
                spec = model,
                compatibilityStatus = ModelCompatibilityStatus.RUNTIME_PACKAGED_NOT_EXTRACTED,
                activeOrRecommendedBackend = ComputeBackend.NONE,
                compatibilityReason = "APK có libstable_diffusion_core.so nhưng nativeLibraryDir chưa có file thực thi. Kiểm tra Gradle useLegacyPackaging và quá trình cài APK.",
                runtimeFailureReason = RuntimeFailureReason.MISSING_NATIVE_JNI_SO,
                readinessMatrix = readinessMatrix,
                recommendedAlternativeModelId = fallbackId,
                recommendedAlternativeReason = fallbackReason
            )
        }

        if (isDitModel && hardware.hasNativeCoreExecutable && !hardware.hasDitEngineExecutable &&
            !hardware.isLocalDreamHttpServerReachable) {
            return ModelEvaluationResult(
                spec = model,
                compatibilityStatus = ModelCompatibilityStatus.MISSING_DIT_RUNTIME,
                activeOrRecommendedBackend = ComputeBackend.NONE,
                compatibilityReason = "Đã có C++ core; DiT chưa build, cần libdit_engine.so từ Hexagon SDK.",
                runtimeFailureReason = RuntimeFailureReason.MISSING_MNN_OR_QNN_RUNTIME,
                readinessMatrix = readinessMatrix,
                recommendedAlternativeModelId = fallbackId,
                recommendedAlternativeReason = fallbackReason
            )
        }
        if (isQnnNpuModel && hardware.hasNativeCoreExecutable && !hardware.hasAppBundledQnnJni &&
            !hardware.isLocalDreamHttpServerReachable) {
            return ModelEvaluationResult(
                spec = model,
                compatibilityStatus = ModelCompatibilityStatus.MISSING_QNN_RUNTIME,
                activeOrRecommendedBackend = ComputeBackend.NONE,
                compatibilityReason = "Đã có C++ core nhưng chưa tìm thấy QNN runtime trong APK/tệp đã giải nén.",
                runtimeFailureReason = RuntimeFailureReason.MISSING_MNN_OR_QNN_RUNTIME,
                readinessMatrix = readinessMatrix,
                recommendedAlternativeModelId = fallbackId,
                recommendedAlternativeReason = fallbackReason
            )
        }

        // 3. Check native runtime executable (libstable_diffusion_core.so / libdit_engine.so) or Local Dream HTTP 8081
        if (!hasRequiredRuntime) {
            val missingBinary = if (isDitModel && !hardware.hasDitEngineExecutable) {
                "libstable_diffusion_core.so, libdit_engine.so"
            } else {
                "libstable_diffusion_core.so"
            }
            return ModelEvaluationResult(
                spec = model,
                compatibilityStatus = ModelCompatibilityStatus.MISSING_RUNTIME,
                activeOrRecommendedBackend = ComputeBackend.NONE,
                compatibilityReason = "Chưa cài đặt native runtime ($missingBinary) trong APK và cổng Local Dream (8081) chưa hoạt động.",
                runtimeFailureReason = RuntimeFailureReason.MISSING_NATIVE_JNI_SO,
                readinessMatrix = readinessMatrix,
                recommendedAlternativeModelId = fallbackId,
                recommendedAlternativeReason = fallbackReason
            )
        }

        // RAM is intentionally not a pre-flight blocker. Native Local Dream reports actual allocation failures.
        if (hardware.freeStorageMb < requiredStorageMb && !hasVerifiedWeightsOnDisk) {
            return ModelEvaluationResult(
                spec = model,
                compatibilityStatus = ModelCompatibilityStatus.INSUFFICIENT_MEMORY,
                activeOrRecommendedBackend = ComputeBackend.NONE,
                compatibilityReason = "Thiếu bộ nhớ trống (còn ${hardware.freeStorageMb} MB / cần $requiredStorageMb MB).",
                runtimeFailureReason = RuntimeFailureReason.INCOMPATIBLE_HARDWARE,
                readinessMatrix = readinessMatrix,
                recommendedAlternativeModelId = fallbackId,
                recommendedAlternativeReason = fallbackReason
            )
        }

        // 5. Compatible!
        val backend = when {
            hardware.isLocalDreamHttpServerReachable && !hardware.hasNativeCoreExecutable -> ComputeBackend.LOCAL_DREAM_HTTP
            isDitModel || isQnnNpuModel -> ComputeBackend.QNN_HTP_NPU
            hardware.hasSystemOpenClSo -> ComputeBackend.MNN_OPENCL_GPU
            else -> ComputeBackend.MNN_ARM_CPU
        }
        val status = when {
            isDitModel -> ModelCompatibilityStatus.EXPERIMENTAL
            backend == ComputeBackend.QNN_HTP_NPU -> ModelCompatibilityStatus.NPU_SUPPORTED
            else -> ModelCompatibilityStatus.CPU_GPU_ONLY
        }
        val ditExperimentalWarning = if (isDitModel) {
            "Thực nghiệm (DiT ~4 GB): Yêu cầu Snapdragon 8 Elite (SM8750+), tiêu thụ nhiều RAM (${model.minRamMb} MB+) và có thể gây ấm máy khi tạo ảnh liên tục."
        } else null

        return ModelEvaluationResult(
            spec = model,
            compatibilityStatus = status,
            activeOrRecommendedBackend = backend,
            compatibilityReason = if (isDitModel) {
                "Thực nghiệm trên ${backend.shortLabel} (cần chú ý RAM & nhiệt độ)."
            } else {
                "Tương thích thực thi trên ${backend.shortLabel}."
            },
            runtimeFailureReason = if (hasVerifiedWeightsOnDisk) RuntimeFailureReason.NONE else RuntimeFailureReason.MODEL_NOT_DOWNLOADED,
            readinessMatrix = readinessMatrix,
            checksumVerificationStatus = if (hasVerifiedWeightsOnDisk) {
                ChecksumVerificationStatus.LOCAL_MANIFEST_SIZE_AND_HASH
            } else {
                ChecksumVerificationStatus.UNVERIFIED_REMOTE_CHECKSUM
            },
            experimentalWarningVi = ditExperimentalWarning
        )
    }

    private fun isLocalPortOpen(host: String, port: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 180)
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun bundledNativeLibraryInApk(libName: String): Boolean {
        val apks = listOfNotNull(context.applicationInfo.sourceDir) +
            context.applicationInfo.splitSourceDirs.orEmpty().toList()
        return apks.any { apk ->
            runCatching {
                java.util.zip.ZipFile(apk).use { zip ->
                    zip.getEntry("lib/arm64-v8a/$libName") != null
                }
            }.getOrDefault(false)
        }
    }

    private fun canLoadNativeLibrary(libName: String): Boolean {
        return try {
            System.loadLibrary(libName)
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun detectSnapdragonTier(socUpper: String, hw: String): Int {
        return when {
            ModelCatalogRegistry.isSdxlCapableSoc(socUpper) ||
                hw.contains("SM8750") || hw.contains("SM8650") || hw.contains("PINEAPPLE") ||
                hw.contains("SUN") || hw.contains("8 GEN 3") || hw.contains("8 ELITE") -> 3
            socUpper in setOf("SM8550", "SM8550P", "QCS8550", "QCM8550", "SM8635") ||
                hw.contains("SM8550") || hw.contains("KALAMA") || hw.contains("8 GEN 2") -> 2
            socUpper.startsWith("SM84") || socUpper.startsWith("SM83") || socUpper.startsWith("SM74") ||
                hw.contains("SM8450") || hw.contains("SM8475") || hw.contains("TARO") || hw.contains("LAHAINA") -> 1
            else -> 0
        }
    }

    private fun readProcCpuInfo(): String {
        return try {
            File("/proc/cpuinfo").takeIf { it.canRead() }
                ?.bufferedReader()
                ?.useLines { lines ->
                    lines.filter {
                        it.startsWith("Hardware", ignoreCase = true) ||
                            it.startsWith("model name", ignoreCase = true) ||
                            it.startsWith("Processor", ignoreCase = true)
                    }.joinToString(" ")
                } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun readProcMemInfoMb(): Pair<Long, Long> {
        return try {
            var totalKb = 0L
            var availKb = 0L
            File("/proc/meminfo").takeIf { it.canRead() }?.forEachLine { line ->
                if (line.startsWith("MemTotal:")) {
                    totalKb = line.replace(Regex("[^0-9]"), "").toLongOrNull() ?: 0L
                } else if (line.startsWith("MemAvailable:")) {
                    availKb = line.replace(Regex("[^0-9]"), "").toLongOrNull() ?: 0L
                }
            }
            (totalKb / 1024L) to (availKb / 1024L)
        } catch (_: Exception) {
            4096L to 2048L
        }
    }
}
