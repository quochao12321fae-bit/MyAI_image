cmake_minimum_required(VERSION 3.18)
project(dit_engine C CXX)

# Built as its own project, not a subdirectory of the core: stable-diffusion.cpp
# and the ggml Hexagon backend want a newer -march and a higher API level than
# the core, which still has to run on every device we support. The two only
# share include/DitEngine.h.

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

set(SDCPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../3rdparty/stable-diffusion.cpp")

# Local fixes that have not landed in the pinned upstream revisions. A patch
# that already reverse-applies is left alone, so reconfiguring is idempotent.
function(apply_local_patch patch_file work_dir)
    execute_process(
        COMMAND git apply --reverse --check "${patch_file}"
        WORKING_DIRECTORY "${work_dir}"
        RESULT_VARIABLE already_applied
        OUTPUT_QUIET ERROR_QUIET
    )
    if(NOT already_applied EQUAL 0)
        execute_process(
            COMMAND git apply "${patch_file}"
            WORKING_DIRECTORY "${work_dir}"
            RESULT_VARIABLE patch_result
            ERROR_VARIABLE patch_error
        )
        if(NOT patch_result EQUAL 0)
            message(FATAL_ERROR "${patch_file}: ${patch_error}")
        endif()
    endif()
endfunction()
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/stable-diffusion.cpp.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/qwen-lora-fused-mlp.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/qwen-lora-fused-slot.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/qwen-lora-runtime-stats.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/qwen-lora-runtime-reset.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/qwen-lora-exact-shape.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/qwen-lora-safetensors-reader.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/qwen-v02-flow-shift.patch" "${SDCPP_DIR}")
# The pinned Qualcomm fork already contains the FLUX.3 transformer runner,
# model builder, flow denoiser and reference-latent path. It was missing the
# dedicated Diffusers tensor-name converter and pre-conversion model detection.
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/flux3-name-conversion.patch" "${SDCPP_DIR}")
# Stream Qwen 2.1 (Base and Turbo) and FLUX.3 weights one transformer block at a time.
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/dit-graph-cuts.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/flux3-streaming.patch" "${SDCPP_DIR}")
# The join depends on both refiners and cannot be grouped with their inputs.
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/z-image-join.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/sampling-progress.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/unet-htp-report.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/require-htp.patch" "${SDCPP_DIR}")
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/flux3-lora-staging.patch" "${SDCPP_DIR}")

configure_file("${CMAKE_CURRENT_SOURCE_DIR}/MyAiConditionCache.hpp"
               "${SDCPP_DIR}/src/conditioning/MyAiConditionCache.hpp" COPYONLY)
apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/condition-cache.patch" "${SDCPP_DIR}")

file(READ "${SDCPP_DIR}/src/name_conversion.cpp" _flux3_name_conversion_source)
file(READ "${SDCPP_DIR}/src/model_loader.cpp" _flux3_model_loader_source)
string(FIND "${_flux3_name_conversion_source}" "convert_diffusers_dit_to_original_flux3" _flux3_converter_index)
string(FIND "${_flux3_name_conversion_source}" "sd_version_is_flux3(version)" _flux3_dispatch_index)
string(FIND "${_flux3_model_loader_source}" "model.diffusion_model.transformer.txt_mode_blocks.0.attn.to_q.weight" _flux3_diffusers_detection_index)
string(FIND "${_flux3_name_conversion_source}" "\"q_proj\"" _flux3_qproj_protection_index)
string(FIND "${_flux3_name_conversion_source}" "\"single_blocks\"" _flux3_single_block_protection_index)
string(FIND "${_flux3_name_conversion_source}" "\"early_stream_modulations\"" _flux3_modulation_protection_index)
if(_flux3_converter_index EQUAL -1 OR
   _flux3_dispatch_index EQUAL -1 OR
   _flux3_diffusers_detection_index EQUAL -1 OR
   _flux3_qproj_protection_index EQUAL -1 OR
   _flux3_single_block_protection_index EQUAL -1 OR
   _flux3_modulation_protection_index EQUAL -1)
    message(FATAL_ERROR "FLUX.3 name conversion/model detection patch was not applied completely")
endif()

# Fail the native build if the adapter architecture mapping or runtime statistics
# hooks were not actually applied to the pinned stable-diffusion.cpp submodule.
file(READ "${SDCPP_DIR}/src/model/adapter/lora.hpp" _qwen_lora_adapter_source)
file(READ "${SDCPP_DIR}/src/pipeline/diffusion_engine.cpp" _qwen_lora_runtime_source)
file(READ "${SDCPP_DIR}/src/stable-diffusion.cpp" _qwen_lora_api_source)
string(FIND "${_qwen_lora_adapter_source}" "lora_source_tensor_aliases" _qwen_lora_mapping_index)
string(FIND "${_qwen_lora_adapter_source}" "do not stop before checking that slot" _qwen_lora_fused_slot_index)
string(FIND "${_qwen_lora_adapter_source}" "void reset_runtime_stats()" _qwen_lora_reset_method_index)
string(FIND "${_qwen_lora_runtime_source}" "lora_model.model->stat(true);" _qwen_lora_stats_index)
string(FIND "${_qwen_lora_runtime_source}" "lora->reset_runtime_stats();" _qwen_lora_reset_call_index)
string(FIND "${_qwen_lora_api_source}" "sd_ctx->sd->lora_stat();" _qwen_lora_hook_index)
file(READ "${SDCPP_DIR}/src/model_io/safetensors_io.cpp" _qwen_safetensors_reader_source)
string(FIND "${_qwen_lora_adapter_source}" "reject same-numel but shape-incompatible LoRA delta" _qwen_lora_exact_shape_index)
string(FIND "${_qwen_safetensors_reader_source}" "ST_MAX_HEADER_SIZE" _qwen_safetensors_header_cap_index)
string(FIND "${_qwen_safetensors_reader_source}" "overlapping safetensors payload ranges" _qwen_safetensors_overlap_check_index)
if(_qwen_lora_mapping_index EQUAL -1 OR
   _qwen_lora_fused_slot_index EQUAL -1 OR
   _qwen_lora_reset_method_index EQUAL -1 OR
   _qwen_lora_stats_index EQUAL -1 OR
   _qwen_lora_reset_call_index EQUAL -1 OR
   _qwen_lora_hook_index EQUAL -1 OR
   _qwen_lora_exact_shape_index EQUAL -1 OR
   _qwen_safetensors_header_cap_index EQUAL -1 OR
   _qwen_safetensors_overlap_check_index EQUAL -1)
    message(FATAL_ERROR "Qwen LoRA mapping/shape or Safetensors validation patch was not applied")
endif()
file(READ "${SDCPP_DIR}/src/pipeline/request.cpp" _qwen_flow_shift_source)
string(FIND "${_qwen_flow_shift_source}" "sd->set_flow_shift(sample_params->flow_shift);" _qwen_flow_shift_index)
if(_qwen_flow_shift_index EQUAL -1)
    message(FATAL_ERROR "Omni v0.2 dynamic Flow Shift hook was not applied")
endif()

# The ggml patch spans multiple files. Check/apply each file independently:
# one part may already be present after a partially completed earlier configure.
function(apply_local_patch_file patch_file work_dir relative_path)
    execute_process(
        COMMAND git apply "--include=${relative_path}" --reverse --check "${patch_file}"
        WORKING_DIRECTORY "${work_dir}"
        RESULT_VARIABLE already_applied
        OUTPUT_QUIET ERROR_QUIET
    )
    if(already_applied EQUAL 0)
        message(STATUS "Local patch already applied: ${relative_path}")
    else()
        execute_process(
            COMMAND git apply "--include=${relative_path}" --check "${patch_file}"
            WORKING_DIRECTORY "${work_dir}"
            RESULT_VARIABLE patch_check
            OUTPUT_QUIET
            ERROR_VARIABLE patch_check_error
        )
        if(NOT patch_check EQUAL 0)
            message(FATAL_ERROR "Patch preflight failed for ${relative_path}: ${patch_check_error}")
        endif()
        execute_process(
            COMMAND git apply "--include=${relative_path}" "${patch_file}"
            WORKING_DIRECTORY "${work_dir}"
            RESULT_VARIABLE patch_result
            ERROR_VARIABLE patch_error
        )
        if(NOT patch_result EQUAL 0)
            message(FATAL_ERROR "Patch application failed for ${relative_path}: ${patch_error}")
        endif()
        message(STATUS "Applied local patch: ${relative_path}")
    endif()
endfunction()

set(GGML_DIR "${SDCPP_DIR}/ggml")
set(GGML_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/ggml.patch")
apply_local_patch_file("${GGML_PATCH}" "${GGML_DIR}" "src/ggml-hexagon/CMakeLists.txt")
apply_local_patch_file("${GGML_PATCH}" "${GGML_DIR}" "src/ggml-hexagon/ggml-hexagon.cpp")
apply_local_patch_file("${GGML_PATCH}" "${GGML_DIR}" "src/ggml-hexagon/htp/cpy-ops.c")

# Measure the actual FastRPC/HTP mapping window before choosing max_vram.
# This is used by DitEngine to avoid assuming every Snapdragon exposes the
# same virtual-memory budget (especially on single-device HTP configurations).
set(GGML_HTP_VMEM_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/ggml-htp-vmem-budget.patch")
apply_local_patch_file("${GGML_HTP_VMEM_PATCH}" "${GGML_DIR}" "src/ggml-hexagon/ggml-hexagon.cpp")

file(READ "${GGML_DIR}/src/ggml-hexagon/ggml-hexagon.cpp" _htp_vmem_source)
string(FIND "${_htp_vmem_source}" "ggml_backend_hexagon_dev_get_vmem" _htp_vmem_hook_index)
# On older v73 DSPs, return queue failures to the host instead of aborting
# the entire app process. v75+ retains upstream behavior; the host-side hook
# reports loss only on architectures where this safe-fail path is enabled.
set(GGML_SOFT_FAIL_PATCH "${CMAKE_CURRENT_SOURCE_DIR}/ggml-hexagon-soft-fail.patch")
apply_local_patch_file("${GGML_SOFT_FAIL_PATCH}" "${GGML_DIR}" "src/ggml-hexagon/ggml-hexagon.cpp")

file(READ "${GGML_DIR}/src/ggml-hexagon/ggml-hexagon.cpp" _htp_vmem_source)
string(FIND "${_htp_vmem_source}" "ggml_backend_hexagon_dev_get_vmem" _htp_vmem_hook_index)
string(FIND "${_htp_vmem_source}" "ggml_backend_hexagon_dev_session_lost" _htp_session_lost_hook_index)
if(_htp_vmem_hook_index EQUAL -1 OR _htp_session_lost_hook_index EQUAL -1)
    message(FATAL_ERROR "Required HTP vmem/session integrity hooks were not applied")
endif()

set(GGML_HEXAGON ON CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(SD_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(SD_BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
# The skels are cross-compiled for the DSP by the Hexagon toolchain; keep the
# prebuilt FastRPC libraries for the Android host side.
set(PREBUILT_LIB_DIR "android_aarch64" CACHE STRING "" FORCE)

add_subdirectory("${SDCPP_DIR}" sdcpp EXCLUDE_FROM_ALL)

add_library(dit_engine SHARED DitEngine.cpp)

target_include_directories(dit_engine PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/../include"
    "${SDCPP_DIR}/include"
    "${SDCPP_DIR}/ggml/include"
)

target_link_libraries(dit_engine PRIVATE stable-diffusion log)

# One exported symbol; everything else stays internal so the core cannot drift
# into calling stable-diffusion.cpp directly. -fvisibility only covers this
# file's own objects, so the version script is what actually hides the symbols
# pulled in from libstable-diffusion.a and ggml.
target_compile_options(dit_engine PRIVATE -fvisibility=hidden)
target_link_options(dit_engine PRIVATE
    "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/dit_engine.map"
    "-Wl,-s"
)

set_target_properties(dit_engine PROPERTIES
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/lib/${CMAKE_ANDROID_ARCH_ABI}"
)

# The DSP-side skels are loaded by FastRPC at run time, so nothing links them
# and EXCLUDE_FROM_ALL would otherwise leave them unbuilt. They ship in the
# same package as the engine, so tie them to this target. The supported catalog
# includes SM8750 (HTP v79) and SM8850 (HTP v81); older skels retain compatibility.
foreach(htp_version v73 v75 v79 v81)
    if(TARGET htp-${htp_version})
        add_dependencies(dit_engine htp-${htp_version})
    endif()
endforeach()
