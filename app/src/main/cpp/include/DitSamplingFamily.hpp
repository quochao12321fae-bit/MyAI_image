#pragma once

#include "DitEngine.h"
#include <string_view>

// Keep the original directory for storage, diagnostics and all non-sampling policies.
// Only catalog checkpoints with the matching native kind inherit LoRA recipes.
inline constexpr std::string_view dit_sampling_family(dit_model_kind kind,
                                                       std::string_view id) {
  if (kind == DIT_MODEL_QWEN_IMAGE_2_1) {
    if (id == "cp_noct_v4" || id == "cp_noct_v3" || id == "cp_aisha_base" ||
        id == "cp_aisha_v52_base")
      return "qwen_image_2_1";
    if (id == "cp_aisha_turbo" || id == "cp_aisha_turbo_int4") return "qwen_image_2_1_turbo";
  }
  if (kind == DIT_MODEL_FLUX2_KLEIN &&
      (id == "cp_pm_klein_base" || id == "cp_aisha_klein_v96" || id == "cp_moody_v3"))
    return "flux2_klein_9b";
  return id;
}
