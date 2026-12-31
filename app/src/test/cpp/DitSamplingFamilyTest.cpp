#include "DitSamplingFamily.hpp"

constexpr auto qwen = DIT_MODEL_QWEN_IMAGE_2_1;
static_assert(dit_sampling_family(qwen, "cp_noct_v3") == "qwen_image_2_1");
static_assert(dit_sampling_family(qwen, "cp_noct_v4") == "qwen_image_2_1");
static_assert(dit_sampling_family(qwen, "cp_aisha_base") == "qwen_image_2_1");
static_assert(dit_sampling_family(qwen, "cp_aisha_turbo") == "qwen_image_2_1_turbo");
static_assert(dit_sampling_family(qwen, "qwen_image_2_1_omni") == "qwen_image_2_1_omni");
static_assert(dit_sampling_family(qwen, "cp_unknown") == "cp_unknown");
static_assert(dit_sampling_family(DIT_MODEL_CUSTOM, "cp_noct_v4") == "cp_noct_v4");
static_assert(dit_sampling_family(qwen, "cp_aisha_v52_base") == "qwen_image_2_1");
static_assert(dit_sampling_family(qwen, "cp_aisha_turbo_int4") == "qwen_image_2_1_turbo");
static_assert(dit_sampling_family(DIT_MODEL_FLUX2_KLEIN, "cp_pm_klein_base") == "flux2_klein_9b");
static_assert(dit_sampling_family(DIT_MODEL_FLUX2_KLEIN, "cp_aisha_klein_v96") == "flux2_klein_9b");
static_assert(dit_sampling_family(DIT_MODEL_FLUX2_KLEIN, "cp_moody_v3") == "flux2_klein_9b");
