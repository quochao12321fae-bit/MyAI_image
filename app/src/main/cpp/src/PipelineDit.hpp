#ifndef PIPELINEDIT_HPP
#define PIPELINEDIT_HPP

#include <dlfcn.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cctype>
#include <cstddef>
#include <filesystem>
#include <limits>
#include <string>
#include <unordered_set>
#include <vector>

#include "DitEngine.h"
#include "Pipeline.hpp"

namespace {
// ChatR Labs Omni v0.2 ComfyUI workflows use ModelSamplingFlux with
// max_shift=0.6935483870967742, base_shift=0.5, and the ComfyUI sequence
// length width*height/(8*8*2*2). Keep this resolution-dependent instead of
// inheriting stable-diffusion.cpp's generic Qwen default shift of 3.0.
float qwen_omni_v02_flow_shift(int width, int height) {
  if (width <= 0 || height <= 0)
    throw std::invalid_argument("Omni v0.2 needs a positive output resolution");
  constexpr double kMaxShift = 0.6935483870967742;
  constexpr double kBaseShift = 0.5;
  constexpr double kBaseSequenceLength = 256.0;
  constexpr double kMaxSequenceLength = 4096.0;
  const double sequenceLength =
      static_cast<double>(width) * static_cast<double>(height) / 256.0;
  const double slope =
      (kMaxShift - kBaseShift) / (kMaxSequenceLength - kBaseSequenceLength);
  const double intercept = kBaseShift - slope * kBaseSequenceLength;
  return static_cast<float>(sequenceLength * slope + intercept);
}

std::string canonical_dit_lora_file(std::string file_name) {
  const auto separator = file_name.find_last_of("/\\");
  if (separator != std::string::npos) file_name = file_name.substr(separator + 1);
  std::transform(file_name.begin(), file_name.end(), file_name.begin(),
                 [](unsigned char value) {
                   return static_cast<char>(std::tolower(value));
                 });

  static const std::unordered_set<std::string> curated_files = {
      "q2.1_quality_lora.safetensors",
      "q2.1_id_lora.safetensors",
      "fusal-qwen-image-2.1-style-hires-exact-r56.safetensors",
      "fusal-qwen-image-2.1-v3-exact-r80.safetensors",
      "fusal-qwen-image-2.1-v4-preview-r80.safetensors",
      "fusal-qwen-image-2.1-turbo-e6-preview-r128.safetensors",
      "chatrlabs-omni-lora-v0.1-bf16.safetensors",
      "chatrlabs-omni-turbo-8step-fp32.safetensors",
      "chatrlabs-omni-turbo-4step-fp32.safetensors",
      "chatrlabs-omni-lora-v0.2-bf16.safetensors",
      "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors",
      "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors",
      "nsfw_qwen_21.safetensors",
      "tumblr_2.1_v3.safetensors",
      "pussy_concepts_qwen_image_2.1.safetensors",
      "femalenudityhelper_-_qwen_2.1.safetensors",
      "genitalia-anatomy-2.1-v1.safetensors",
      "qwen21_fullbody_pass2_fp16.safetensors",
      "fullbody_pass2_fp16.safetensors",
      "qwen21_fullbody.safetensors",
      "qwen21_fullbody_pass2.safetensors",
      "qwen-image-2.1-uncensored-lora.safetensors",
      "qwen-image-2.1-turbo-manga-lora-v2.safetensors",
      "tiny-london-v3.safetensors"
  };
  const std::string canonical_f23g = "nsfw_qwen_21.safetensors";
  const auto is_f23g_alias = [](const std::string &name) {
    return name == "nsfw_qwen_lora.safetensors" ||
           name == "nsfw qwen lora.safetensors" ||
           name == "nsfw-qwen-lora.safetensors" ||
           name == "nsfw_20qwen_20lora.safetensors" ||
           name == "nsfw%20qwen%20lora.safetensors";
  };
  if (file_name == canonical_f23g || is_f23g_alias(file_name))
    return canonical_f23g;
  if (curated_files.find(file_name) != curated_files.end()) return file_name;

  const std::string extension = ".safetensors";
  if (file_name.size() > extension.size() &&
      file_name.compare(file_name.size() - extension.size(), extension.size(),
                        extension) == 0) {
    const size_t stem_end = file_name.size() - extension.size();
    const size_t suffix = file_name.rfind('_', stem_end);
    if (suffix != std::string::npos && suffix + 1 < stem_end) {
      const bool duplicate_index = std::all_of(
          file_name.begin() + static_cast<std::ptrdiff_t>(suffix + 1),
          file_name.begin() + static_cast<std::ptrdiff_t>(stem_end),
          [](unsigned char value) { return std::isdigit(value) != 0; });
      if (duplicate_index) {
        const std::string duplicate_base =
            file_name.substr(0, suffix) + extension;
        if (duplicate_base == canonical_f23g || is_f23g_alias(duplicate_base))
          return canonical_f23g;
        if (curated_files.find(duplicate_base) != curated_files.end())
          return duplicate_base;
      }
    }
  }
  return file_name;
}

bool is_f23g_qwen_lora(const std::string &file_name) {
  return canonical_dit_lora_file(file_name) == "nsfw_qwen_21.safetensors";
}
}  // namespace

// Z-Image Turbo, FLUX.2/Klein and Qwen Image 2.1, run by libdit_engine.so.
//
// Unlike every other pipeline here, this one owns no graphs and no scheduler:
// the engine does the whole txt2img/img2img/inpaint round trip behind the DitEngine
// ABI, so generate() is overridden wholesale and the per-stage hooks are never
// reached. The engine ships as a separate APK native library and is dlopened
// at startup; its FastRPC skels are copied from assets to the DSP search path.
//
// These are DiT models with RoPE, with none of the fixed-canvas padding that
// SDXL and Anima need. Android limits dimensions to the HTP/VAE-safe grid.
class PipelineDit : public Pipeline {
 public:
  PipelineDit(TextEncoder &text_encoder, const std::string &model_dir,
              std::string engine_path, std::string diffusion_model_path,
              std::string llm_path, std::string llm_vision_path,
              std::string vae_path, dit_model_kind kind, std::string backend,
              std::string params_backend, int n_threads, int vae_tile_size,
              bool img2img_enabled)
      : Pipeline(text_encoder, model_dir, /*sdxl=*/false, /*use_v_pred=*/false),
        // Shared by Qwen Image 2.1 Base and Turbo. Kotlin's DitLoraRepository
        // stores model-specific selection settings separately under model_dir.
        lora_dir_(std::filesystem::path(model_dir).parent_path() /
                  "shared_dit_loras" / "adapters"),
        engine_path_(std::move(engine_path)),
        diffusion_model_path_(std::move(diffusion_model_path)),
        llm_path_(std::move(llm_path)),
        llm_vision_path_(std::move(llm_vision_path)),
        vae_path_(std::move(vae_path)),
        kind_(kind),
        backend_(std::move(backend)),
        params_backend_(std::move(params_backend)),
        n_threads_(n_threads),
        vae_tile_size_(vae_tile_size),
        img2img_enabled_(img2img_enabled),
        model_dir_name_(std::filesystem::path(model_dir).filename().string()),
        qwen_turbo_(model_dir_name_ == "qwen_image_2_1_turbo") {}

  ~PipelineDit() override {
    if (ctx_ && api_) api_->destroy(ctx_);
    if (handle_) dlclose(handle_);
  }

  bool initialize() override {
    handle_ = dlopen(engine_path_.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!handle_) {
      QNN_ERROR("dlopen %s failed: %s", engine_path_.c_str(), dlerror());
      return false;
    }
    auto get_api = reinterpret_cast<dit_engine_get_api_fn>(
        dlsym(handle_, DIT_ENGINE_ENTRY_SYMBOL));
    if (!get_api) {
      QNN_ERROR("engine entry point missing: %s", dlerror());
      return false;
    }
    api_ = get_api(DIT_ENGINE_ABI_VERSION);
    if (!api_) {
      QNN_ERROR("engine ABI mismatch; core wants v%d", DIT_ENGINE_ABI_VERSION);
      return false;
    }
    api_->set_log_callback(&PipelineDit::forwardLog, nullptr);

    dit_ctx_params params{};
    params.kind = kind_;
    params.diffusion_model_path = diffusion_model_path_.c_str();
    params.llm_path = llm_path_.c_str();
    params.llm_vision_path =
        llm_vision_path_.empty() ? nullptr : llm_vision_path_.c_str();
    params.vae_path = vae_path_.c_str();
    params.backend = backend_.c_str();
    params.params_backend = params_backend_.c_str();
    params.n_threads = n_threads_;
    params.flash_attn = true;
    // Required, not just an optimization: the Hexagon backend repacks every
    // F16 1x1/3x3 conv weight into the HMX tile layout on upload, and only the
    // direct-conv kernel reads that layout. Without it every VAE conv falls
    // back to im2col + mul_mat over the repacked weights.
    params.vae_conv_direct = true;

    ctx_ = api_->create(&params);
    if (!ctx_) {
      QNN_ERROR("engine create failed: %s", api_->last_error(nullptr));
      return false;
    }
    QNN_INFO("DiT engine loaded from %s", engine_path_.c_str());
    return true;
  }

  bool supportsImg2Img() const override { return img2img_enabled_; }
  bool supportsReferenceEditing() const override {
    return img2img_enabled_ && isNativeEditModel();
  }
  bool supportsUltrafix() const override { return false; }

  GenerationResult generate(GenerationRequest &req,
                            const ProgressCallback &progress_callback) override {
    if (!ctx_ || !api_) throw std::runtime_error("DiT engine not initialized");
    if (req.prompt.empty()) throw std::invalid_argument("Prompt empty");
    if (safety_interpreter_ && !safety_session_)
      throw std::runtime_error("SafetyChecker missing");
    if (req.img2img && !supportsImg2Img())
      throw std::runtime_error("img2img not available (disabled)");
    const size_t pixel_count =
        static_cast<size_t>(req.width) * static_cast<size_t>(req.height);
    if (req.img2img && req.img_data.size() != 3 * pixel_count)
      throw std::invalid_argument("Invalid img_data");
    if (req.has_mask &&
        (!req.img2img || req.mask_data_full.size() != 3 * pixel_count))
      throw std::invalid_argument("Invalid mask_data");
    if (!req.reference_images.empty() && !isNativeEditModel())
      throw std::invalid_argument(
          "native reference editing is not supported by this DiT model");
    if (req.reference_images.size() > maxNativeReferenceImages())
      throw std::invalid_argument(
          "too many reference images for this DiT model (maximum " +
          std::to_string(maxNativeReferenceImages()) + ")");

    // ChatR Labs few-step Turbo adapters are model-specific. The Omni checkpoint
    // already contains the rank-128 Omni adapter merged into the transformer;
    // only one of the two distilled runtime adapters may be active.
    const auto hasLoraFile = [&](const char *file_name) {
      return std::any_of(req.loras.begin(), req.loras.end(), [&](const auto &selection) {
        return canonical_dit_lora_file(selection.file_name) == file_name;
      });
    };
    const bool hasOmniV01Turbo8 =
        hasLoraFile("chatrlabs-omni-turbo-8step-fp32.safetensors");
    const bool hasOmniV01Turbo4 =
        hasLoraFile("chatrlabs-omni-turbo-4step-fp32.safetensors");
    const auto omniV01Base = std::find_if(
        req.loras.begin(), req.loras.end(), [](const auto &selection) {
          return canonical_dit_lora_file(selection.file_name) ==
                 "chatrlabs-omni-lora-v0.1-bf16.safetensors";
        });
    const bool hasOmniV01Base = omniV01Base != req.loras.end();

    const bool hasOmniTurbo8 =
        hasLoraFile("chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors");
    const bool hasOmniTurbo4 =
        hasLoraFile("chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors");
    const auto omniBase = std::find_if(
        req.loras.begin(), req.loras.end(), [](const auto &selection) {
          return canonical_dit_lora_file(selection.file_name) ==
                 "chatrlabs-omni-lora-v0.2-bf16.safetensors";
        });
    const bool hasOmniBase = omniBase != req.loras.end();
    const bool hasOmniV01Turbo = hasOmniV01Turbo8 || hasOmniV01Turbo4;
    const bool hasOmniV02Turbo = hasOmniTurbo8 || hasOmniTurbo4;
    const bool hasAnyOmniV01 = hasOmniV01Base || hasOmniV01Turbo;
    const bool hasAnyOmniV02 = hasOmniBase || hasOmniV02Turbo;
    const bool hasAnyOmniTurbo = hasOmniV01Turbo || hasOmniV02Turbo;
    if (hasAnyOmniV01 && hasAnyOmniV02) {
      throw std::invalid_argument(
          "Do not mix ChatR Labs Omni v0.1 and v0.2 adapters in one request");
    }
    const bool hasF23gLora = std::any_of(
        req.loras.begin(), req.loras.end(), [](const auto &selection) {
          return is_f23g_qwen_lora(selection.file_name);
        });
    if (hasF23gLora) {
      if (model_dir_name_ != "qwen_image_2_1") {
        throw std::invalid_argument(
            "F23G is supported only on Qwen Image 2.1 Base");
      }
      if (hasAnyOmniV01 || hasOmniBase || hasOmniTurbo8 || hasOmniTurbo4) {
        throw std::invalid_argument(
            "F23G has a different sampling recipe from Omni; run F23G by itself");
      }
      if (req.steps < 25 || std::abs(req.cfg - 1.0f) > 0.0001f ||
          req.scheduler_type != "er_sde" || req.noise_scheduler != "beta") {
        throw std::invalid_argument(
            "F23G requires 25+ steps, CFG 1.0, ER-SDE sampler and Beta scheduler");
      }
    }
    if (hasOmniBase && model_dir_name_ != "qwen_image_2_1" &&
        model_dir_name_ != "qwen_image_2_1_uncensored_gguf") {
      throw std::invalid_argument(
          "Omni v0.2 base adapter is only valid on raw Qwen Image 2.1 Base checkpoints; the Omni checkpoint is already merged");
    }
    if (hasOmniBase && std::abs(omniBase->weight - 1.0f) > 0.0001f) {
      throw std::invalid_argument("Omni v0.2 base adapter requires strength 1.0");
    }
    if (hasOmniV01Base && model_dir_name_ != "qwen_image_2_1") {
      throw std::invalid_argument(
          "Omni v0.1 Base is only valid on the original Qwen Image 2.1 Base checkpoint");
    }
    if (hasOmniV01Base && std::abs(omniV01Base->weight - 1.0f) > 0.0001f) {
      throw std::invalid_argument("Omni v0.1 Base adapter requires strength 1.0");
    }
    if ((hasOmniV01Turbo8 || hasOmniV01Turbo4) &&
        model_dir_name_ != "qwen_image_2_1") {
      throw std::invalid_argument(
          "Omni v0.1 Turbo adapters are only valid on the original Qwen Image 2.1 Base checkpoint");
    }
    if ((hasOmniV01Turbo8 || hasOmniV01Turbo4) && !hasOmniV01Base) {
      throw std::invalid_argument(
          "Omni v0.1 Turbo requires the matching Omni v0.1 Base adapter");
    }
    if ((hasOmniV01Turbo8 || hasOmniV01Turbo4) &&
        std::any_of(req.loras.begin(), req.loras.end(), [](const auto &selection) {
          const auto identity = canonical_dit_lora_file(selection.file_name);
          const bool isOmniV01Turbo =
              identity == "chatrlabs-omni-turbo-8step-fp32.safetensors" ||
              identity == "chatrlabs-omni-turbo-4step-fp32.safetensors";
          return isOmniV01Turbo && std::abs(selection.weight - 1.0f) > 0.0001f;
        })) {
      throw std::invalid_argument("Omni v0.1 Turbo adapters require strength 1.0");
    }
    if (hasOmniV01Turbo8 && hasOmniV01Turbo4) {
      throw std::invalid_argument("Select either the 8-step or 4-step Omni v0.1 Turbo adapter, not both");
    }
    // Both releases publish clean-reference editing, not masked inpainting.
    if (hasAnyOmniTurbo && req.img2img && req.has_mask) {
      throw std::invalid_argument(
          "ChatR Labs Omni Turbo supports clean-reference editing, not inpaint masks");
    }

    if ((hasOmniTurbo8 || hasOmniTurbo4) &&
        std::any_of(req.loras.begin(), req.loras.end(), [](const auto &selection) {
          const auto identity = canonical_dit_lora_file(selection.file_name);
          const bool isOmniTurbo =
              identity == "chatrlabs-omni-turbo-v0.2-8step-fp32.safetensors" ||
              identity == "chatrlabs-omni-turbo-v0.2-4step-fp32.safetensors";
          return isOmniTurbo && std::abs(selection.weight - 1.0f) > 0.0001f;
        })) {
      throw std::invalid_argument("Omni v0.2 Turbo adapters require strength 1.0");
    }
    if (hasOmniTurbo8 || hasOmniTurbo4) {
      if (model_dir_name_ != "qwen_image_2_1" &&
          model_dir_name_ != "qwen_image_2_1_omni" &&
          model_dir_name_ != "qwen_image_2_1_uncensored_gguf") {
        throw std::invalid_argument(
            "ChatR Labs Omni Turbo adapters are enabled only for supported Qwen Image 2.1 checkpoints");
      }
      if (hasOmniTurbo8 && hasOmniTurbo4) {
        throw std::invalid_argument(
            "Select either the 8-step or 4-step Omni Turbo adapter, not both");
      }
      if ((model_dir_name_ == "qwen_image_2_1" ||
           model_dir_name_ == "qwen_image_2_1_uncensored_gguf") && !hasOmniBase) {
        throw std::invalid_argument(
            "Raw Qwen Image 2.1 Base checkpoints require Omni v0.2 base adapter before Turbo 4/8-step");
      }
      // The active Turbo adapter owns its sampling recipe. Resolve it here as
      // a final native-side guard as well as in Kotlin, so alternate API callers
      // cannot accidentally run 20/25 steps or a non-unit CFG.
      const int expected_steps = hasOmniTurbo8 ? 8 : 4;
      if (req.steps != expected_steps || std::abs(req.cfg - 1.0f) > 0.0001f) {
        QNN_INFO("Overriding request sampling for Omni Turbo LoRA: steps %d -> %d, CFG %.3f -> 1.0",
                 req.steps, expected_steps, req.cfg);
      }
    }

    api_->set_preview_interval(
        ctx_, req.show_diffusion_process ? req.show_diffusion_stride : 0);

    // img2img/inpaint arrives as planar float CHW in [-1,1]; the engine takes
    // packed RGB8, the same layout it hands back.
    std::vector<uint8_t> init_rgb;
    if (req.img2img && !req.img_data.empty())
      init_rgb = planarFloatToRgb(req.img_data, req.width, req.height);
    // RequestParser keeps the full-resolution mask as three identical CHW
    // planes for the built-in pipelines. stable-diffusion.cpp wants one
    // packed grayscale plane and performs its own model-specific latent
    // downsampling, which is important because these DiTs do not use the
    // built-in pipelines' four-channel latent layout.
    std::vector<uint8_t> mask_gray;
    if (req.has_mask)
      mask_gray = planarMaskToGray(req.mask_data_full, req.width, req.height);

    // Unified generation/edit models consume clean, separately VAE-encoded
    // references (and Qwen also sends them through its VLM). Explicit
    // reference_images keep their source aspect ratios and are authoritative.
    // When none are supplied, the init image becomes reference 1. Generic latent
    // img2img and explicit inpaint paths may also use init_rgb as a noised init
    // latent; unmasked FLUX.2 Klein editing is reference-only (see below).
    const bool native_edit =
        isNativeEditModel() && (!req.reference_images.empty() || req.img2img);
    const bool hasOmniTurbo = hasAnyOmniTurbo;
    // Stock Qwen Image 2.1 Turbo has no model-native inpaint conditioning in
    // the pinned upstream pipeline: its mask is enforced by MyAI's strict
    // output compositor. Use the complete 8-step clean-reference schedule so
    // the candidate edit is not weakened by the generic 0.65 img2img strength;
    // the compositor still copies every unmasked source pixel exactly.
    const bool fullScheduleForMaskedQwenTurbo =
        qwen_turbo_ && req.img2img && req.has_mask;
    // Omni Turbo clean-reference editing also ignores the generic UI strength.
    const bool fullScheduleForOmniTurbo =
        hasOmniTurbo && req.img2img && !req.has_mask;
    const float effective_denoise_strength =
        (fullScheduleForMaskedQwenTurbo || fullScheduleForOmniTurbo)
            ? 1.0f
            : req.denoise_strength;
    if (fullScheduleForMaskedQwenTurbo) {
      QNN_INFO("[MyAI-Inpaint] stock Qwen Turbo mask edit: denoise_strength %.3f -> 1.0; " 
               "full 8-step candidate generation; strict white-mask composite preserves unmasked pixels.",
               req.denoise_strength);
    }
    if (fullScheduleForOmniTurbo) {
      QNN_INFO("Omni Turbo I2I: clean-reference mode; full 4/8-step schedule retained (UI edit strength ignored).");
    }
    // FLUX.2 Klein editing is reference-latent conditioning, not generic
    // SDEdit img2img. The source image is already encoded as a clean reference
    // above; also passing it as init_image would create a second, independently
    // noised latent path and over-condition the same source. Keep the generic
    // init-latent route for masked inpainting and other architectures only.
    const bool kleinReferenceOnlyEdit =
        kind_ == DIT_MODEL_FLUX2_KLEIN && req.img2img && !req.has_mask;
    const bool edit_from_base =
        native_edit && req.img2img && !kleinReferenceOnlyEdit &&
        (req.has_mask || effective_denoise_strength < 1.0f);
    if (kleinReferenceOnlyEdit) {
      QNN_INFO("[MyAI-FLUX2-Edit] reference-latent mode; source image is supplied once as a clean reference; generic denoise strength %.3f does not create an init latent.",
               req.denoise_strength);
    }
    std::vector<const uint8_t *> reference_ptrs;
    std::vector<int> reference_widths;
    std::vector<int> reference_heights;
    if (native_edit) {
      // If the client supplied explicit clean references, they are authoritative.
      // Keep init_rgb separate for denoise/mask latent initialization; otherwise
      // the resized init image would be duplicated as a distorted reference and
      // the original-aspect source would be lost.
      if (!init_rgb.empty() && req.reference_images.empty()) {
        reference_ptrs.push_back(init_rgb.data());
        reference_widths.push_back(req.width);
        reference_heights.push_back(req.height);
      }
      for (const auto &ref : req.reference_images) {
        if (ref.rgb.empty() || ref.width <= 0 || ref.height <= 0)
          throw std::invalid_argument("Invalid reference image");
        reference_ptrs.push_back(ref.rgb.data());
        reference_widths.push_back(ref.width);
        reference_heights.push_back(ref.height);
      }
    }

    std::vector<std::string> lora_path_storage;
    std::vector<const char *> lora_path_ptrs;
    std::vector<float> lora_weights;
    if (!req.loras.empty()) {
      std::error_code ec;
      const auto lora_root = std::filesystem::canonical(lora_dir_, ec);
      if (ec || !std::filesystem::is_directory(lora_root))
        throw std::runtime_error("LoRA directory is missing for this model");
      lora_path_storage.reserve(req.loras.size());
      lora_weights.reserve(req.loras.size());
      for (const auto &selection : req.loras) {
        if (selection.file_name.empty() ||
            selection.file_name.find('/') != std::string::npos ||
            selection.file_name.find('\\') != std::string::npos ||
            selection.file_name.find("..") != std::string::npos ||
            !std::isfinite(selection.weight) || selection.weight < 0.0f ||
            selection.weight > 2.0f)
          throw std::invalid_argument("Invalid DiT LoRA selection");
        ec.clear();
        const auto resolved = std::filesystem::canonical(lora_root / selection.file_name, ec);
        if (ec || resolved.parent_path() != lora_root ||
            !std::filesystem::is_regular_file(resolved, ec) || ec)
          throw std::runtime_error("Selected LoRA file is missing or outside model storage: " +
                                   selection.file_name);
        lora_path_storage.push_back(resolved.string());
        lora_weights.push_back(selection.weight);
      }
      lora_path_ptrs.reserve(lora_path_storage.size());
      for (const auto &path : lora_path_storage) lora_path_ptrs.push_back(path.c_str());
    }

    dit_gen_params params{};
    params.flow_shift = std::numeric_limits<float>::infinity();
    const bool useOmniV02Shift =
        model_dir_name_ == "qwen_image_2_1_omni" ||
        hasOmniBase || hasOmniTurbo8 || hasOmniTurbo4;
    if (useOmniV02Shift) {
      params.flow_shift = qwen_omni_v02_flow_shift(req.width, req.height);
      const double sequenceLength =
          static_cast<double>(req.width) * static_cast<double>(req.height) / 256.0;
      QNN_INFO("[MyAI-FlowShift] Omni v0.2; resolution=%dx%d; sequence=%.1f; shift=%.8f",
               req.width, req.height, sequenceLength, params.flow_shift);
    }
    params.lora_paths = lora_path_ptrs.empty() ? nullptr : lora_path_ptrs.data();
    params.lora_weights = lora_weights.empty() ? nullptr : lora_weights.data();
    params.lora_count = static_cast<int>(lora_path_ptrs.size());
    params.prompt = req.prompt.c_str();
    // ChatR Labs' standard Omni v0.2 recipe uses true CFG 5.0. An empty
    // negative prompt disables true CFG in the upstream Qwen pipeline, so use
    // a single-space unconditional prompt when the user leaves it blank.
    const bool hasOmniV02Recipe = hasAnyOmniV02;
    const bool hasOmniV01Recipe = hasAnyOmniV01;
    const std::string effective_negative_prompt =
        (hasOmniV02Recipe || hasOmniV01Recipe) && req.negative_prompt.empty()
            ? " "
            : req.negative_prompt;
    params.negative_prompt = effective_negative_prompt.c_str();
    params.width = req.width;
    params.height = req.height;
    // The regular Omni v0.2 adapter was evaluated at 35 steps / CFG 5.
    // The matching Turbo adapter replaces that schedule with its own 8/4-step
    // CFG-1 recipe. Preserve user settings for unrelated adapters/checkpoints.
    const int effective_steps = (hasOmniTurbo8 || hasOmniV01Turbo8) ? 8 :
                               (hasOmniTurbo4 || hasOmniV01Turbo4) ? 4 :
                               (hasOmniBase || hasOmniV01Base) ? 35 : req.steps;
    const float effective_cfg = hasAnyOmniTurbo ? 1.0f :
                                (hasOmniBase || hasOmniV01Base) ? 5.0f : req.cfg;
    params.steps = qwen_turbo_ ? 8 : effective_steps;
    params.cfg_scale = qwen_turbo_ ? 1.0f : effective_cfg;
    // FLUX.2 Klein 9B Distilled is guidance-distilled with a fixed
    // embedded guidance value of 1.0. The generic 3.5 value belongs to the
    // other guidance-distilled DiT path and can degrade Klein output quality.
    params.guidance = (kind_ == DIT_MODEL_FLUX2_KLEIN ||
                          kind_ == DIT_MODEL_FLUX3_KLEIN)
                             ? 1.0f
                             : kDistilledGuidance;
    params.seed = static_cast<int64_t>(req.seed);
    // ChatR Labs Omni v0.2 base and Turbo adapters use ER-SDE + Simple,
    // including when composed at runtime on raw Base. Do not silently replace
    // the requested recipe with Euler: that changes the published schedule.
    // The stock Qwen Image 2.1 Turbo checkpoint remains on its separate Euler sigma table.
    std::string effectiveSampleMethod = "euler";
    if (hasF23gLora) {
      // The request was preflighted against the exact F23G recipe above.
      // Do not let the generic Qwen Base Euler default overwrite ER-SDE.
      effectiveSampleMethod = "er_sde";
    } else if (hasAnyOmniV02) {
      // v0.2 explicitly uses ER-SDE + Simple; v0.1 retains the
      // FlowMatchEuler pipeline default and must not inherit this branch.
      effectiveSampleMethod = "er_sde";
    } else if (hasOmniV01Base || hasOmniV01Turbo) {
      effectiveSampleMethod = "euler";
    } else if ((model_dir_name_ == "qwen_image_2_1_omni" ||
                model_dir_name_ == "qwen_image_2_1_uncensored_gguf") &&
               !hasOmniTurbo8 && !hasOmniTurbo4) {
      if (req.scheduler_type != "er_sde" && req.scheduler_type != "euler") {
        throw std::invalid_argument(
            "Qwen Uncensored checkpoints support ER-SDE or Euler for standard generation");
      }
      effectiveSampleMethod = req.scheduler_type;
    }
    params.sample_method = effectiveSampleMethod.c_str();
    // Turbo adapters require the v0.2 Simple schedule regardless of
    // stale UI/API scheduler fields. Standard Omni/Base recipes continue to
    // use the scheduler resolved by Kotlin.
    const char *effective_noise_scheduler =
        hasOmniV02Recipe ? "simple" :
        (req.noise_scheduler.empty() ? nullptr : req.noise_scheduler.c_str());
    params.scheduler = effective_noise_scheduler;
    QNN_INFO("[MyAI-DiT-Sampling] model=%s; steps=%d; cfg_scale=%.3f; guidance_embed=%.3f; sampler=%s; scheduler=%s",
             model_dir_name_.c_str(), params.steps, params.cfg_scale,
             params.guidance, params.sample_method,
             effective_noise_scheduler ? effective_noise_scheduler : "model-default");
    QNN_INFO("[MyAI-OmniRecipe] model=%s; v01_base=%d; v01_turbo8=%d; v01_turbo4=%d; "
             "v02_base=%d; v02_turbo8=%d; v02_turbo4=%d; steps=%d; cfg=%.3f; sampler=%s; noise_scheduler=%s; flow_shift=%.6f; lora_count=%d",
             model_dir_name_.c_str(), hasOmniV01Base ? 1 : 0,
             hasOmniV01Turbo8 ? 1 : 0, hasOmniV01Turbo4 ? 1 : 0,
             hasOmniBase ? 1 : 0, hasOmniTurbo8 ? 1 : 0, hasOmniTurbo4 ? 1 : 0,
             params.steps, params.cfg_scale, params.sample_method,
             effective_noise_scheduler ? effective_noise_scheduler : "model-default",
             params.flow_shift, params.lora_count);
    for (const auto &selection : req.loras) {
      QNN_INFO("[MyAI-OmniLoRA] file=%s; strength=%.3f",
               selection.file_name.c_str(), selection.weight);
    }
    // Omni Turbo 8/4-step adapters use their version-specific schedule.
    // Leave custom_sigmas unset so the native Qwen scheduler computes the
    // adapter's default schedule. The stock Qwen Image 2.1 Turbo checkpoint
    // below keeps its own explicit Euler sigma table.
    if (qwen_turbo_) {
      // FemaleNudityHelper explicitly requires the official Qwen Image 2.1
      // Turbo schedule. Keep this tied to the Turbo model directory, not all
      // Qwen Base requests that share the same native model kind.
      static constexpr float kQwenTurboSigmas[] = {
          1.0f, 0.978453f, 0.95418f, 0.926626f, 0.89508f,
          0.845148f, 0.704534f, 0.414568f, 0.0f};
      params.custom_sigmas = kQwenTurboSigmas;
      params.custom_sigma_count =
          static_cast<int>(sizeof(kQwenTurboSigmas) / sizeof(kQwenTurboSigmas[0]));
    }
    params.denoise_strength = effective_denoise_strength;
    if ((!native_edit || edit_from_base) && !init_rgb.empty()) {
      params.init_image_rgb = init_rgb.data();
      params.init_width = req.width;
      params.init_height = req.height;
    }
    if (!mask_gray.empty()) {
      params.mask_image = mask_gray.data();
      params.mask_width = req.width;
      params.mask_height = req.height;
      const auto minmax = std::minmax_element(mask_gray.begin(), mask_gray.end());
      const size_t editablePixels = static_cast<size_t>(std::count_if(
          mask_gray.begin(), mask_gray.end(), [](uint8_t value) { return value >= 128; }));
      QNN_INFO("[MyAI-Inpaint] model=%s; init=%dx%d; mask=%dx%d; mask_min=%u; mask_max=%u; " 
               "editable_pixels=%zu/%zu; denoise=%.3f; native_mask_forwarded=1",
               model_dir_name_.c_str(), params.init_width, params.init_height,
               params.mask_width, params.mask_height,
               static_cast<unsigned>(*minmax.first),
               static_cast<unsigned>(*minmax.second),
               editablePixels, mask_gray.size(), effective_denoise_strength);
    } else if (req.has_mask) {
      QNN_WARN("[MyAI-Inpaint] request has_mask=1 but converted mask buffer is empty; " 
               "mask will not be forwarded.");
    }
    if (!reference_ptrs.empty()) {
      params.reference_images_rgb = reference_ptrs.data();
      params.reference_widths = reference_widths.data();
      params.reference_heights = reference_heights.data();
      params.reference_image_count = static_cast<int>(reference_ptrs.size());
    }
    // Full-frame VAE scratch is shape-dependent, not just area-dependent:
    // a tall/narrow canvas can exceed one latent tile on its long axis while
    // its total pixel count remains below the square-area threshold. FLUX.2
    // Klein 9B uses a 16x VAE and this setting is expressed in latent pixels
    // (64 latent = 1024 image pixels in the pinned stable-diffusion.cpp).
    const bool vae_tile_by_area =
        static_cast<long long>(req.width) * req.height > kTileAbovePixels;
    const bool flux2_klein_9b_long_axis =
        kind_ == DIT_MODEL_FLUX2_KLEIN &&
        model_dir_name_ == "flux2_klein_9b" &&
        req.width != req.height &&
        vae_tile_size_ > 0 &&
        static_cast<long long>(std::max(req.width, req.height)) >
            static_cast<long long>(vae_tile_size_) * 16LL;
    const bool enable_vae_tiling =
        vae_tile_size_ > 0 && (vae_tile_by_area || flux2_klein_9b_long_axis);
    if (enable_vae_tiling) {
      params.vae_tile_size = vae_tile_size_;
      params.vae_tile_overlap = 0.25f;
    }
    QNN_INFO("[MyAI-VAE-Tiling] model=%s; size=%dx%d; enabled=%d; area_rule=%d; klein9b_long_axis=%d; tile=%d latent; overlap=%.2f",
             model_dir_name_.c_str(), req.width, req.height,
             enable_vae_tiling ? 1 : 0, vae_tile_by_area ? 1 : 0,
             flux2_klein_9b_long_axis ? 1 : 0,
             enable_vae_tiling ? params.vae_tile_size : 0,
             enable_vae_tiling ? params.vae_tile_overlap : 0.0f);

    // One slot per VAE encode before sampling: every reference, plus the
    // init latent for img2img/inpaint.
    const int pre_sample_steps =
        static_cast<int>(reference_ptrs.size()) +
        (params.init_image_rgb != nullptr ? 1 : 0);
    Callbacks callbacks{&req, &progress_callback, nullptr, {}, 0, 0, 0, false,
                        fullScheduleForMaskedQwenTurbo ||
                            (native_edit && params.init_image_rgb == nullptr),
                        pre_sample_steps};
    const auto start = std::chrono::high_resolution_clock::now();

    uint8_t *out_pixels = nullptr;
    int out_width = 0;
    int out_height = 0;
    int out_channels = 0;
    const bool ok = api_->generate(ctx_, &params, &PipelineDit::forwardProgress,
                                   &PipelineDit::forwardPreview, &callbacks,
                                   &out_pixels, &out_width, &out_height,
                                   &out_channels);
    if (!ok) {
      // A progress callback that threw (client hung up) is reported by the
      // engine as a cancellation; rethrow the original so /generate answers
      // with the real reason.
      if (callbacks.pending) std::rethrow_exception(callbacks.pending);
      throw std::runtime_error(std::string("DiT generation failed: ") +
                               api_->last_error(ctx_));
    }

    const auto total = std::chrono::duration_cast<std::chrono::milliseconds>(
                           std::chrono::high_resolution_clock::now() - start)
                           .count();

    if ((out_channels != 3 && out_channels != 4) || !out_pixels ||
        out_width <= 0 || out_height <= 0) {
      if (out_pixels) api_->free_image(out_pixels);
      throw std::runtime_error("DiT returned invalid output buffer or dimensions");
    }
    GenerationResult result;
    result.image_data.assign(
        out_pixels, out_pixels + static_cast<size_t>(out_width) * out_height *
                                     out_channels);
    api_->free_image(out_pixels);
    if (req.has_mask && req.user_supplied_mask) {
      // Qwen's native VAE/DiT path can return a canvas rounded to its internal
      // patch grid instead of the exact request canvas. The mask and source
      // image are always expressed in request coordinates. Normalize only the
      // generated candidate to that canvas before compositing; the final
      // unmasked pixels are still copied/blended from the original request.
      if (out_width != req.width || out_height != req.height) {
        QNN_WARN("[MyAI-Inpaint] DiT returned %dx%d for requested %dx%d; resizing generated candidate before strict mask composite.",
                 out_width, out_height, req.width, req.height);
        result.image_data = resizeInterleavedImage(
            result.image_data, out_width, out_height, req.width, req.height,
            out_channels);
        out_width = req.width;
        out_height = req.height;
      }
      blendInpaintResult(result.image_data, out_channels, req);
    }
    // Qwen Base plus an explicitly selected uncensored/anatomy adapter is also
    // an intentional local uncensored configuration. Do not let an optional
    // generic image checker silently replace a successfully generated result
    // with a white canvas for this explicit user-selected combination.
    const bool hasExplicitUncensoredQwenLora = std::any_of(
        req.loras.begin(), req.loras.end(), [](const auto &selection) {
          const auto identity = canonical_dit_lora_file(selection.file_name);
          return identity == "nsfw_qwen_21.safetensors" ||
                 identity == "pussy_concepts_qwen_image_2.1.safetensors" ||
                 identity == "femalenudityhelper_-_qwen_2.1.safetensors" ||
                 identity == "genitalia-anatomy-2.1-v1.safetensors" ||
                 identity == "qwen-image-2.1-uncensored-lora.safetensors";
        });
    const bool isUncensoredQwenBaseWithAdapter =
        model_dir_name_ == "qwen_image_2_1" && hasExplicitUncensoredQwenLora;
    const bool skipGenericSafetyChecker =
        model_dir_name_ == "qwen_image_2_1_omni" ||
        model_dir_name_ == "qwen_image_2_1_uncensored_gguf" ||
        isUncensoredQwenBaseWithAdapter;
    if (skipGenericSafetyChecker) {
      QNN_INFO(
          "Skipping generic NSFW output checker for explicitly selected "
          "uncensored Qwen checkpoint/adapter configuration.");
    } else {
      // generate() is overridden wholesale here, so the base class's safety pass
      // never runs on its own; the filter build depends on this call.
      applySafetyChecker(result.image_data, out_width, out_height, out_channels);
    }
    result.width = out_width;
    result.height = out_height;
    result.channels = out_channels;
    result.generation_time_ms = static_cast<int>(total);
    result.first_step_time_ms = callbacks.first_step_ms;
    return result;
  }

 protected:
  bool canSkipUncond() const override { return false; }
  bool previewSupported() const override { return true; }

  // The base class drives these from its own denoising loop, which generate()
  // replaces entirely. Reaching one means a caller went around the override,
  // so fail loudly rather than pretend to encode or decode anything.
  void encodeText(const ProcessedPromptPair &, bool, bool,
                  Conditioning &) override {
    throw std::logic_error("DiT engine owns text encoding");
  }
  void vaeEncode(const GenerationRequest &, const float *, float *,
                 float *) override {
    throw std::logic_error("DiT engine owns the VAE encoder");
  }
  void vaeDecode(const GenerationRequest &, const float *, float *) override {
    throw std::logic_error("DiT engine owns the VAE decoder");
  }
  void runUnetStep(const GenerationRequest &, const float *, float, bool,
                   Conditioning &, float *) override {
    throw std::logic_error("DiT engine owns the denoising loop");
  }

 private:
  // Used by guidance-distilled DiTs; Qwen ignores this field. Qwen's default
  // CFG scale is 1, which keeps sampling conditional-only.
  static constexpr float kDistilledGuidance = 3.5f;
  // 1536x1536 still decodes whole on the devices this runs on; 2048 does not.
  static constexpr long kTileAbovePixels = 1536L * 1536L;

  bool isNativeEditModel() const {
    // Krea 2 Turbo is published by Local Dream as text-to-image only.
    return kind_ == DIT_MODEL_FLUX2_KLEIN ||
           kind_ == DIT_MODEL_FLUX3_KLEIN ||
           kind_ == DIT_MODEL_QWEN_IMAGE_2_1;
  }

  size_t maxNativeReferenceImages() const {
    if (kind_ == DIT_MODEL_FLUX3_KLEIN) return 10U;
    return kind_ == DIT_MODEL_KREA_2_TURBO ? 1U : 3U;
  }

  struct Callbacks {
    GenerationRequest *req;
    const ProgressCallback *progress;
    std::exception_ptr pending;
    std::string preview_b64;
    int first_step_ms = 0;
    // Highest effective sampling step seen so far. The engine marks model
    // loading and VAE work with total_steps=0 so those counters cannot move
    // the generation bar.
    int sampled_steps = 0;
    int sample_steps = 0;
    bool sampling_started = false;
    bool full_sampling_schedule = false;
    int pre_sample_steps = 0;
  };

  static std::vector<uint8_t> planarFloatToRgb(const std::vector<float> &planar,
                                               int width, int height) {
    const size_t plane = static_cast<size_t>(width) * height;
    if (planar.size() < plane * 3) return {};
    std::vector<uint8_t> rgb(plane * 3);
    for (size_t i = 0; i < plane; ++i) {
      for (int c = 0; c < 3; ++c) {
        const float v = (planar[c * plane + i] + 1.0f) / 2.0f * 255.0f;
        rgb[i * 3 + c] = static_cast<uint8_t>(std::clamp(v, 0.0f, 255.0f));
      }
    }
    return rgb;
  }

  static std::vector<uint8_t> planarMaskToGray(
      const std::vector<float> &planar, int width, int height) {
    const size_t plane = static_cast<size_t>(width) * height;
    if (planar.size() < plane) return {};
    std::vector<uint8_t> gray(plane);
    for (size_t i = 0; i < plane; ++i) {
      const float v = std::clamp(planar[i], 0.0f, 1.0f) * 255.0f;
      gray[i] = static_cast<uint8_t>(std::lround(v));
    }
    return gray;
  }

  // Bilinear resize for interleaved RGB8/RGBA8 candidate images. Used only
  // when a DiT backend returns a patch-grid-rounded canvas for a masked edit.
  // Source image and mask remain untouched in request coordinates.
  static std::vector<uint8_t> resizeInterleavedImage(
      const std::vector<uint8_t> &source, int source_width, int source_height,
      int target_width, int target_height, int channels) {
    if (source_width <= 0 || source_height <= 0 || target_width <= 0 ||
        target_height <= 0 || (channels != 3 && channels != 4) ||
        source.size() != static_cast<size_t>(source_width) * source_height *
                             channels) {
      throw std::invalid_argument("Invalid DiT resize input");
    }
    std::vector<uint8_t> output(static_cast<size_t>(target_width) *
                                target_height * channels);
    const float scale_x = static_cast<float>(source_width) / target_width;
    const float scale_y = static_cast<float>(source_height) / target_height;
    for (int y = 0; y < target_height; ++y) {
      const float fy = (static_cast<float>(y) + 0.5f) * scale_y - 0.5f;
      const int y0 = std::clamp(static_cast<int>(std::floor(fy)), 0,
                                source_height - 1);
      const int y1 = std::min(y0 + 1, source_height - 1);
      const float wy = std::clamp(fy - std::floor(fy), 0.0f, 1.0f);
      for (int x = 0; x < target_width; ++x) {
        const float fx = (static_cast<float>(x) + 0.5f) * scale_x - 0.5f;
        const int x0 = std::clamp(static_cast<int>(std::floor(fx)), 0,
                                  source_width - 1);
        const int x1 = std::min(x0 + 1, source_width - 1);
        const float wx = std::clamp(fx - std::floor(fx), 0.0f, 1.0f);
        for (int c = 0; c < channels; ++c) {
          const auto at = [&](int sx, int sy) {
            return static_cast<float>(
                source[(static_cast<size_t>(sy) * source_width + sx) *
                           channels +
                       c]);
          };
          const float top = at(x0, y0) * (1.0f - wx) + at(x1, y0) * wx;
          const float bottom = at(x0, y1) * (1.0f - wx) + at(x1, y1) * wx;
          output[(static_cast<size_t>(y) * target_width + x) * channels + c] =
              static_cast<uint8_t>(std::clamp(
                  std::lround(top * (1.0f - wy) + bottom * wy), 0L, 255L));
        }
      }
    }
    return output;
  }

  // Latent masking keeps the unpainted region structurally fixed, but a VAE
  // encode/decode round trip still changes its pixels slightly. Match the
  // built-in pipelines by blending the decoded result against the exact input
  // image before returning it to previews/history/export.
  static void blendInpaintResult(std::vector<uint8_t> &pixels, int channels,
                                 const GenerationRequest &req) {
    const int width = req.width;
    const int height = req.height;
    const size_t plane = static_cast<size_t>(width) * height;
    if ((channels != 3 && channels != 4) ||
        pixels.size() != static_cast<size_t>(channels) * plane ||
        req.img_data.size() != 3 * plane ||
        req.mask_data_full.size() != 3 * plane)
      throw std::invalid_argument("Invalid DiT inpaint buffers");

    std::vector<int> shape = {3, height, width};
    xt::xarray<float> generated = xt::zeros<float>(shape);
    xt::xarray<float> original = xt::zeros<float>(shape);
    xt::xarray<float> mask = xt::zeros<float>(shape);
    std::copy(req.img_data.begin(), req.img_data.end(), original.begin());
    std::copy(req.mask_data_full.begin(), req.mask_data_full.end(),
              mask.begin());
    for (size_t i = 0; i < plane; ++i) {
      const int y = static_cast<int>(i / width);
      const int x = static_cast<int>(i % width);
      for (int c = 0; c < 3; ++c)
        generated(c, y, x) =
            static_cast<float>(pixels[i * channels + c]) / 127.5f - 1.0f;
    }

    auto blended = laplacianPyramidBlend(original, generated, mask);

    for (size_t i = 0; i < plane; ++i) {
      const int y = static_cast<int>(i / width);
      const int x = static_cast<int>(i % width);
      for (int c = 0; c < 3; ++c) {
        const float v = (blended(c, y, x) + 1.0f) * 127.5f;
        pixels[i * channels + c] =
            static_cast<uint8_t>(std::clamp(v, 0.0f, 255.0f));
      }
      if (channels == 4) {
        const float mask_value =
            std::clamp(req.mask_data_full[i], 0.0f, 1.0f);
        const float alpha = mask_value * pixels[i * 4 + 3] +
                            (1.0f - mask_value) * 255.0f;
        pixels[i * 4 + 3] =
            static_cast<uint8_t>(std::clamp(alpha, 0.0f, 255.0f));
      }
    }
  }

  static bool forwardProgress(int step, int total_steps, float step_seconds,
                              void *user_data) {
    auto *cb = static_cast<Callbacks *>(user_data);
    if (total_steps > 0) {
      cb->sampling_started = true;
      cb->sample_steps = total_steps;
      cb->sampled_steps =
          std::max(cb->sampled_steps, std::clamp(step, 0, total_steps));
      if (step == 1)
        cb->first_step_ms = static_cast<int>(step_seconds * 1000.0f);
    }

    // img2img/inpaint first encodes the source image, so reserve one slot
    // before sampling. Every mode reserves the last slot for VAE decode. Most
    // importantly, use the *effective* step count reported by the engine:
    // denoise strength trims a 4-step Klein request to only 1-3 sampling steps.
    const int expected_steps =
        cb->full_sampling_schedule || !cb->req->img2img ||
                cb->req->denoise_strength >= 1.0f
            ? std::max(1, cb->req->steps)
            : std::clamp(
                  static_cast<int>(cb->req->steps *
                                   cb->req->denoise_strength) +
                      1,
                  1, std::max(1, cb->req->steps));
    const int sample_steps =
        cb->sample_steps > 0 ? cb->sample_steps : expected_steps;
    const int pre_sample = cb->pre_sample_steps;
    const int scale = pre_sample + sample_steps + 1;
    const int reported = cb->sampling_started
                             ? pre_sample + cb->sampled_steps
                             : 0;

    try {
      (*cb->progress)(reported, scale, cb->preview_b64);
      cb->preview_b64.clear();
      return true;
    } catch (...) {
      // The core signals a dropped client by throwing out of the callback;
      // that cannot cross the C ABI, so park it and ask the engine to stop.
      cb->pending = std::current_exception();
      return false;
    }
  }

  static void forwardPreview(int, const uint8_t *rgb, int width, int height,
                             void *user_data) {
    auto *cb = static_cast<Callbacks *>(user_data);
    if (!rgb || width <= 0 || height <= 0) return;
    std::vector<uint8_t> data(
        rgb, rgb + static_cast<size_t>(width) * height * 3);
    if (cb->req->preview_format == "jpeg") {
      data = encodeJPEG(data, width, height, 75);
    } else if (cb->req->preview_format == "png") {
      data = encodePNG(data, width, height);
    }
    cb->preview_b64 = base64_encode(std::string(data.begin(), data.end()));
  }

  static void forwardLog(int level, const char *text, void *) {
    if (level >= 3) {
      QNN_ERROR("[dit] %s", text);
    } else {
      QNN_INFO("[dit] %s", text);
    }
  }

  const std::filesystem::path lora_dir_;
  const std::string engine_path_;
  const std::string diffusion_model_path_;
  const std::string llm_path_;
  const std::string llm_vision_path_;
  const std::string vae_path_;
  const dit_model_kind kind_;
  const std::string backend_;
  const std::string params_backend_;
  const int n_threads_;
  const int vae_tile_size_;
  const bool img2img_enabled_;
  const std::string model_dir_name_;
  const bool qwen_turbo_;

  void *handle_ = nullptr;
  const dit_engine_api *api_ = nullptr;
  dit_ctx *ctx_ = nullptr;
};

#endif  // PIPELINEDIT_HPP
