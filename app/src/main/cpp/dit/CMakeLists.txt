apply_local_patch("${CMAKE_CURRENT_SOURCE_DIR}/stable-diffusion.cpp.patch" "${SDCPP_DIR}")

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
