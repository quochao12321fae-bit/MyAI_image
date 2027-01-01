// libdit_engine.so: stable-diffusion.cpp behind the narrow DitEngine ABI.
//
// Everything specific to stable-diffusion.cpp and ggml stays on this side of
// the boundary, so the core never includes their headers and never links their
// objects. See include/DitEngine.h for the contract.

#include "DitEngine.h"
#include "SdxlCpuPlan.h"

#include <sched.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <list>
#include <limits>
#include <mutex>
#include <string>
#include <vector>

#include "ggml-backend.h"
#include "stable-diffusion.h"

namespace {

// stable-diffusion.cpp installs progress, preview and log callbacks globally
// rather than per context, so the engine routes them through the generation
// that is currently running. Generations are serialized by g_gen_mutex, which
// makes "currently running" unambiguous.
std::mutex g_gen_mutex;

struct ActiveGeneration {
  dit_progress_cb progress = nullptr;
  dit_preview_cb preview = nullptr;
  void *user_data = nullptr;
  dit_ctx *ctx = nullptr;
  bool cancelled = false;
};

ActiveGeneration g_active;

dit_log_cb g_log_cb = nullptr;
void *g_log_user_data = nullptr;

std::string g_create_error;

bool image_pixel_count(const sd_image_t &image, size_t *pixel_count) {
  if (!pixel_count || image.width == 0 || image.height == 0) return false;
  const size_t width = static_cast<size_t>(image.width);
  const size_t height = static_cast<size_t>(image.height);
  if (height > std::numeric_limits<size_t>::max() / width) return false;
  const size_t pixels = width * height;
  if (pixels > std::numeric_limits<size_t>::max() / 4) return false;
  *pixel_count = pixels;
  return true;
}

// Qwen Image 2.1 has a native RGBA VAE. Per-step preview callbacks still carry
// RGB, so composite straight alpha over white for previews only. The final
// result keeps the original RGBA allocation and channel count.
void image_to_rgb(const sd_image_t &image, size_t pixel_count, uint8_t *rgb) {
  if (image.channel == 3) {
    std::memcpy(rgb, image.data, pixel_count * 3);
    return;
  }

  for (size_t i = 0; i < pixel_count; ++i) {
    const uint8_t *rgba = image.data + i * 4;
    uint8_t *dst = rgb + i * 3;
    const unsigned alpha = rgba[3];
    for (size_t channel = 0; channel < 3; ++channel) {
      dst[channel] = static_cast<uint8_t>(
          (static_cast<unsigned>(rgba[channel]) * alpha +
           255u * (255u - alpha) + 127u) /
          255u);
    }
  }
}

}  // namespace

struct dit_ctx {
  sd_ctx_t *sd = nullptr;
  dit_model_kind kind = DIT_MODEL_Z_IMAGE;
  std::string last_error;
  std::string budget_warning;
  int preview_interval = 0;
  // HTP session state is retained across generations. A lost DSP session is
  // never allowed to produce another apparently successful image.
  std::string htp_dev_name;
  bool htp_lost = false;
};

namespace {

constexpr size_t kMiB = 1024 * 1024;
constexpr size_t kHtpBudgetHeadroom = 256 * kMiB;
constexpr size_t kDitComputeReserve = 1024 * kMiB;
constexpr const char *kHtpSessionLostMsg =
    "htp_session_lost: the HTP (DSP) session was lost. Reload the model before "
    "starting another generation.";

struct HtpAutoBudget {
  std::string max_vram;
  bool params_disk = false;
  int arch = 0;
};

std::string diffusion_device_name(const char *backend) {
  const std::string spec = backend ? backend : "";
  const std::string key = "diffusion=";
  size_t pos = spec.find(key);
  if (pos == std::string::npos) return "HTP0";
  pos += key.size();
  const size_t end = spec.find(',', pos);
  return spec.substr(pos, end == std::string::npos ? std::string::npos : end - pos);
}

bool htp_auto_budget(const dit_ctx_params *params, HtpAutoBudget *out) {
  if (!params || !out || !params->diffusion_model_path) return false;
  const std::string dev_name = diffusion_device_name(params->backend);
  ggml_backend_dev_t dev = ggml_backend_dev_by_name(dev_name.c_str());
  if (!dev) return false;

  // Each active HTP device owns a separate FastRPC window. The measured
  // single-device budget is only valid when one HTP device is registered.
  if (ggml_backend_reg_dev_count(ggml_backend_dev_backend_reg(dev)) >= 2)
    return false;

  using get_vmem_fn = bool (*)(ggml_backend_dev_t, int *, size_t *);
  auto get_vmem = reinterpret_cast<get_vmem_fn>(
      ggml_backend_reg_get_proc_address(
          ggml_backend_dev_backend_reg(dev),
          "ggml_backend_hexagon_dev_get_vmem"));
  int arch = 0;
  size_t vmem = 0;
  if (!get_vmem || !get_vmem(dev, &arch, &vmem)) return false;
  out->arch = arch;
  if (vmem <= kHtpBudgetHeadroom) return false;

  const size_t budget = vmem - kHtpBudgetHeadroom;
  const double gib =
      std::floor(static_cast<double>(budget) / (1024.0 * kMiB) * 1000.0) /
      1000.0;
  char value[32];
  std::snprintf(value, sizeof(value), "%.3f", gib);
  out->max_vram = value;

  std::error_code ec;
  const auto dit_bytes =
      std::filesystem::file_size(params->diffusion_model_path, ec);
  out->params_disk =
      ec || dit_bytes > budget || kDitComputeReserve > budget - dit_bytes;

  char message[320];
  std::snprintf(
      message, sizeof(message),
      "[MyAI-HTP-Budget] %s v%d maps %zu MiB; max_vram=%s GiB; DiT=%llu MiB; "
      "parameter_policy=%s",
      dev_name.c_str(), arch, vmem / kMiB, out->max_vram.c_str(),
      ec ? 0ull : static_cast<unsigned long long>(dit_bytes / kMiB),
      out->params_disk ? "all=disk" : "configured");
  if (g_log_cb) g_log_cb(SD_LOG_INFO, message, g_log_user_data);
  return true;
}

// Some Hexagon versions expose a session-loss query. Older/current v73 builds
// can report a queue failure after graph execution; versions without this
// optional hook safely return false and retain the normal upstream behavior.
bool htp_session_lost(const std::string &dev_name) {
  if (dev_name.empty()) return false;
  ggml_backend_dev_t dev = ggml_backend_dev_by_name(dev_name.c_str());
  if (!dev) return false;
  using lost_fn = bool (*)(ggml_backend_dev_t);
  auto is_lost = reinterpret_cast<lost_fn>(
      ggml_backend_reg_get_proc_address(
          ggml_backend_dev_backend_reg(dev),
          "ggml_backend_hexagon_dev_session_lost"));
  return is_lost && is_lost(dev);
}


void forward_log(enum sd_log_level_t level, const char *text, void *) {
  if (g_active.ctx && text) {
    // The manager may report budget pressure as a warning before the generic
    // segment error. Preserve it only when the segment actually fails.
    if (std::strstr(text, "cannot make enough memory available on HTP")) {
      g_active.ctx->budget_warning.assign(text, std::min<std::size_t>(std::strlen(text), 600));
    }
    if (level == SD_LOG_ERROR && text[0] != '\0' && g_active.ctx->last_error.empty()) {
      g_active.ctx->last_error.assign(text, std::min<std::size_t>(
          std::strlen(text), 1200));
    }
  }
  if (g_log_cb) g_log_cb(static_cast<int>(level), text ? text : "", g_log_user_data);
}

void forward_progress(int step, int steps, float time, void *) {
  if (!g_active.progress) return;
  // A zero total marks non-sampling work. Still forward it so a disconnected
  // client can cancel a long VAE encode/decode or lazy parameter load, but do
  // not let those unrelated counters drive the UI progress bar.
  if (!g_active.progress(step, steps, time, g_active.user_data)) {
    // The callback asked to stop. sd_cancel_generation only takes effect at
    // the next step boundary, so record it for the generate() return path.
    g_active.cancelled = true;
    if (g_active.ctx && g_active.ctx->sd) sd_cancel_generation(g_active.ctx->sd, SD_CANCEL_ALL);
  }
}

void forward_preview(int step, int frame_count, sd_image_t *frames, bool, void *) {
  if (!g_active.preview || frame_count < 1 || !frames || !frames[0].data) return;
  const sd_image_t &frame = frames[0];
  size_t pixel_count = 0;
  if (!image_pixel_count(frame, &pixel_count)) return;
  if (frame.channel == 3) {
    g_active.preview(step, frame.data, static_cast<int>(frame.width),
                     static_cast<int>(frame.height), g_active.user_data);
    return;
  }
  if (frame.channel != 4) return;

  try {
    std::vector<uint8_t> rgb(pixel_count * 3);
    image_to_rgb(frame, pixel_count, rgb.data());
    g_active.preview(step, rgb.data(), static_cast<int>(frame.width),
                     static_cast<int>(frame.height), g_active.user_data);
  } catch (...) {
    // A preview is optional; allocation failure must not abort generation.
  }
}

dit_ctx *engine_create(const dit_ctx_params *params) {
  g_create_error.clear();
  if (!params || !params->diffusion_model_path || !params->llm_path || !params->vae_path) {
    g_create_error = "missing model paths";
    return nullptr;
  }

  sd_ctx_params_t sd_params;
  sd_ctx_params_init(&sd_params);
  sd_params.lora_apply_mode = LORA_APPLY_AT_RUNTIME;
  sd_params.diffusion_model_path = params->diffusion_model_path;
  sd_params.llm_path = params->llm_path;
  sd_params.llm_vision_path = params->llm_vision_path;
  sd_params.vae_path = params->vae_path;
  sd_params.n_threads = params->n_threads > 0 ? params->n_threads : 4;
  sd_params.flash_attn = params->flash_attn;
  sd_params.diffusion_flash_attn = params->flash_attn;
  sd_params.vae_conv_direct = params->vae_conv_direct;
  std::list<std::string> paths;
  if (params->kind == DIT_MODEL_CUSTOM) {
    const auto root = std::filesystem::path(params->diffusion_model_path).parent_path();
    auto component = [&](const char *name) -> const char * {
      auto path = root / name;
      if (!std::filesystem::is_regular_file(path)) return nullptr;
      paths.push_back(path.string());
      return paths.back().c_str();
    };
    sd_params.model_path = component("checkpoint.safetensors");
    sd_params.diffusion_model_path = component("dit.safetensors");
    sd_params.vae_path = component("vae.safetensors");
    sd_params.clip_l_path = component("clip_l.safetensors");
    sd_params.clip_g_path = component("clip_g.safetensors");
    sd_params.clip_vision_path = component("clip_vision.safetensors");
    sd_params.t5xxl_path = component("t5xxl.safetensors");
    sd_params.llm_path = component("llm.gguf");
    sd_params.llm_vision_path = component("llm_vision.gguf");
    if (!sd_params.model_path && !sd_params.diffusion_model_path) {
      g_create_error = "Custom model needs a checkpoint or DiT / UNet";
      return nullptr;
    }
    if (params->backend && std::string(params->backend) == "all=CPU")
      sd_params.vae_conv_direct = false;
    if (std::getenv("MYAI_REQUIRE_HTP")) {
      if (!params->backend || std::strcmp(params->backend, "diffusion=HTP0,te=HTP0,vae=HTP0") != 0 ||
          !sd_params.model_path || !ggml_backend_dev_by_name("HTP0")) {
        g_create_error = "Checkpoint requires Hexagon HTP0.";
        return nullptr;
      }
      // Both networks must read the HMX layout used for FP16 convolution weights.
      sd_params.diffusion_conv_direct = true;
      sd_params.vae_conv_direct = true;
      sd_params.disable_prefetch = true;
      if (g_log_cb) g_log_cb(SD_LOG_INFO, "[HTP preferred] UNet+CLIP+VAE requested on HTP0", g_log_user_data);
    }
  }
  // Avoid holding two FLUX.3 blocks alongside runtime adapters in the HTP mapping window.
  if (params->kind == DIT_MODEL_FLUX3_KLEIN ||
      (params->kind == DIT_MODEL_FLUX2_KLEIN && params->diffusion_model_path &&
       std::filesystem::path(params->diffusion_model_path).extension() == ".gguf"))
    sd_params.disable_prefetch = true;
  if (params->backend && params->backend[0]) sd_params.backend = params->backend;
  if (params->params_backend && params->params_backend[0])
    sd_params.params_backend = params->params_backend;

  const char *budget_env = std::getenv("MYAI_SDXL_CPU_BUDGET");
  if (budget_env && params->kind == DIT_MODEL_CUSTOM && sd_params.model_path &&
      params->backend && std::strcmp(params->backend, "all=CPU") == 0) {
    cpu_set_t mask;
    CPU_ZERO(&mask);
    const int allowed = sched_getaffinity(0, sizeof(mask), &mask) == 0 ? CPU_COUNT(&mask) : 0;
    const uint64_t budget = std::strtoull(budget_env, nullptr, 10);
    std::error_code error;
    const auto bytes = std::filesystem::file_size(sd_params.model_path, error);
    const auto plan = sdxl_cpu_plan(allowed, budget, error ? 0 : bytes);
    sd_params.n_threads = plan.threads;
    if (plan.map_weights) {
      // Disk residency bypasses mmap in ModelManager. Runtime LoRAs keep
      // this mapping read-only and leave the checkpoint unchanged.
      sd_params.params_backend = "all=CPU";
      sd_params.enable_mmap = true;
    }
    if (g_log_cb) {
      const auto message = "SDXL CPU threads=" + std::to_string(plan.threads) +
          " weights=" + (plan.map_weights ? "mmap" : "disk") +
          " budgetMiB=" + std::to_string(budget >> 20);
      g_log_cb(SD_LOG_INFO, message.c_str(), g_log_user_data);
    }
  }

  // Query the actual FastRPC mapping window instead of assuming a fixed HTP
  // budget. If the DiT plus inference activations cannot fit, stream all model
  // components from disk; this policy is isolated to the native DiT runtime.
  HtpAutoBudget auto_budget;
  if (!(params->kind == DIT_MODEL_CUSTOM && params->backend && std::string(params->backend) == "all=CPU") &&
      htp_auto_budget(params, &auto_budget)) {
    sd_params.max_vram = auto_budget.max_vram.c_str();
    if (auto_budget.params_disk) sd_params.params_backend = "all=disk";
  }

  auto *ctx = new dit_ctx();
  ctx->kind = params->kind;
  ctx->htp_dev_name = diffusion_device_name(params->backend);
  ctx->sd = new_sd_ctx(&sd_params);
  if (!ctx->sd) {
    g_create_error = "new_sd_ctx failed";
    delete ctx;
    return nullptr;
  }
  return ctx;
}

void engine_destroy(dit_ctx *ctx) {
  if (!ctx) return;
  if (ctx->sd) free_sd_ctx(ctx->sd);
  delete ctx;
}

bool engine_generate(dit_ctx *ctx, const dit_gen_params *params, dit_progress_cb progress,
                     dit_preview_cb preview, void *user_data, uint8_t **out_pixels,
                     int *out_width, int *out_height, int *out_channels) {
  if (!ctx || !ctx->sd || !params || !out_pixels || !out_channels) return false;
  ctx->last_error.clear();
  ctx->budget_warning.clear();

  std::lock_guard<std::mutex> lock(g_gen_mutex);

  if (ctx->htp_lost) {
    ctx->last_error = kHtpSessionLostMsg;
    return false;
  }

  sd_img_gen_params_t gen;
  sd_img_gen_params_init(&gen);
  gen.prompt = params->prompt ? params->prompt : "";
  gen.negative_prompt = params->negative_prompt ? params->negative_prompt : "";
  gen.width = params->width;
  gen.height = params->height;
  gen.seed = params->seed;
  gen.batch_count = 1;
  gen.sample_params.sample_steps = params->steps;
  gen.sample_params.guidance.txt_cfg = params->cfg_scale;
  gen.sample_params.guidance.distilled_guidance = params->guidance;
  if (std::isnan(params->flow_shift) ||
      (std::isfinite(params->flow_shift) && params->flow_shift <= 0.0f)) {
    ctx->last_error = "invalid flow shift";
    return false;
  }
  gen.sample_params.flow_shift = params->flow_shift;
  if (g_log_cb && std::isfinite(params->flow_shift)) {
    const std::string flow_log =
        "[MyAI-FlowShift] explicit=" + std::to_string(params->flow_shift);
    g_log_cb(SD_LOG_INFO, flow_log.c_str(), g_log_user_data);
  }

  std::vector<float> custom_sigmas;
  if (params->custom_sigma_count < 0 || params->custom_sigma_count > 64 ||
      (params->custom_sigma_count > 0 && !params->custom_sigmas) ||
      (params->custom_sigma_count == 0 && params->custom_sigmas)) {
    ctx->last_error = "invalid custom sigma schedule";
    return false;
  }
  if (params->custom_sigma_count > 0) {
    if (params->custom_sigma_count != params->steps + 1) {
      ctx->last_error = "custom sigma count must equal sampling steps + 1";
      return false;
    }
    custom_sigmas.assign(params->custom_sigmas,
                         params->custom_sigmas + params->custom_sigma_count);
    if (custom_sigmas.front() != 1.0f || custom_sigmas.back() != 0.0f) {
      ctx->last_error = "custom sigma schedule must start at 1 and end at 0";
      return false;
    }
    for (size_t i = 0; i < custom_sigmas.size(); ++i) {
      if (!std::isfinite(custom_sigmas[i]) || custom_sigmas[i] < 0.0f ||
          custom_sigmas[i] > 1.0f ||
          (i > 0 && custom_sigmas[i] > custom_sigmas[i - 1])) {
        ctx->last_error = "custom sigma schedule must be finite and descending";
        return false;
      }
    }
    gen.sample_params.custom_sigmas = custom_sigmas.data();
    gen.sample_params.custom_sigmas_count =
        static_cast<int>(custom_sigmas.size());
    if (g_log_cb) {
      const std::string sigma_log =
          "[MyAI-Sigma] custom schedule active; steps=" +
          std::to_string(custom_sigmas.size() - 1) + "; boundaries=" +
          std::to_string(custom_sigmas.size());
      g_log_cb(SD_LOG_INFO, sigma_log.c_str(), g_log_user_data);
    }
  }

  std::vector<sd_lora_t> request_loras;
  if (params->lora_count < 0 || params->lora_count > 8 ||
      (params->lora_count > 0 && (!params->lora_paths || !params->lora_weights))) {
    ctx->last_error = "invalid LoRA request";
    return false;
  }
  request_loras.reserve(static_cast<size_t>(params->lora_count));
  for (int i = 0; i < params->lora_count; ++i) {
    const char *path = params->lora_paths[i];
    const float weight = params->lora_weights[i];
    if (!path || !path[0] || !std::isfinite(weight) || weight < 0.0f || weight > 2.0f) {
      ctx->last_error = "invalid LoRA path or weight";
      return false;
    }
    request_loras.push_back({false, weight, path});
  }
  gen.loras = request_loras.empty() ? nullptr : request_loras.data();
  gen.lora_count = static_cast<uint32_t>(request_loras.size());
  // Explicitly record the request-to-upstream handoff. The upstream loader's
  // own tensor-match diagnostics are forwarded through forward_log(); this
  // message only proves that MyAI supplied runtime adapters, not that every
  // tensor matched or visibly changed the generated image.
  if (!request_loras.empty() && g_log_cb) {
    std::string handoff = "[MyAI-LoRA] runtime handoff count=" +
                          std::to_string(request_loras.size());
    for (size_t i = 0; i < request_loras.size(); ++i) {
      const auto &lora = request_loras[i];
      const char *leaf = std::strrchr(lora.path, '/');
      handoff += "; " + std::string(leaf ? leaf + 1 : lora.path) +
                 "@" + std::to_string(lora.multiplier);
    }
    g_log_cb(SD_LOG_INFO, handoff.c_str(), g_log_user_data);
  }

  if (params->sample_method && params->sample_method[0])
    gen.sample_params.sample_method = str_to_sample_method(params->sample_method);
  if (params->scheduler && params->scheduler[0]) {
    const auto scheduler = str_to_scheduler(params->scheduler);
    if (scheduler == SCHEDULER_COUNT) {
      ctx->last_error = std::string("unsupported scheduler: ") + params->scheduler;
      return false;
    }
    gen.sample_params.scheduler = scheduler;
  }

  if (params->init_image_rgb && params->init_width > 0 && params->init_height > 0) {
    gen.init_image.width = static_cast<uint32_t>(params->init_width);
    gen.init_image.height = static_cast<uint32_t>(params->init_height);
    gen.init_image.channel = 3;
    gen.init_image.data = const_cast<uint8_t *>(params->init_image_rgb);
    gen.strength = params->denoise_strength;
  }

  if (params->mask_image && params->mask_width > 0 && params->mask_height > 0) {
    if (!gen.init_image.data) {
      ctx->last_error = "inpaint mask requires an init image";
      return false;
    }
    if (params->mask_width != params->init_width ||
        params->mask_height != params->init_height) {
      ctx->last_error = "inpaint mask dimensions do not match init image";
      return false;
    }
    gen.mask_image.width = static_cast<uint32_t>(params->mask_width);
    gen.mask_image.height = static_cast<uint32_t>(params->mask_height);
    gen.mask_image.channel = 1;
    gen.mask_image.data = const_cast<uint8_t *>(params->mask_image);
  }

  std::vector<sd_image_t> reference_images;
  if (params->reference_image_count > 0) {
    if (!params->reference_images_rgb ||
        !params->reference_widths || !params->reference_heights) {
      ctx->last_error = "invalid reference images";
      return false;
    }
    reference_images.reserve(params->reference_image_count);
    for (int i = 0; i < params->reference_image_count; ++i) {
      if (!params->reference_images_rgb[i] || params->reference_widths[i] <= 0 ||
          params->reference_heights[i] <= 0) {
        ctx->last_error = "invalid reference image";
        return false;
      }
      reference_images.push_back(
          {static_cast<uint32_t>(params->reference_widths[i]),
           static_cast<uint32_t>(params->reference_heights[i]), 3,
           const_cast<uint8_t *>(params->reference_images_rgb[i])});
    }
    gen.ref_images = reference_images.data();
    gen.ref_images_count = static_cast<int>(reference_images.size());
    // Never route Z-Image Turbo references through the FLUX.2 preset.
    // The official Turbo checkpoint is text-to-image only; Z-Image-Edit /
    // Omni-Base are separate editing variants and are not interchangeable.
    // Qwen Base and Turbo intentionally share the Qwen native model kind.
    if (ctx->kind == DIT_MODEL_Z_IMAGE) {
      ctx->last_error =
          "Z-Image Turbo does not support native image editing/reference conditioning. "
          "Select an image-edit model instead.";
      return false;
    }
    gen.ref_image_args =
        ctx->kind == DIT_MODEL_QWEN_IMAGE_2_1
            ? "preset=qwen"
            : ctx->kind == DIT_MODEL_KREA_2_TURBO
                  ? "preset=krea2_ostris_edit"
                  : "preset=flux2";
  }

  if (params->vae_tile_size > 0) {
    gen.vae_tiling_params.enabled = true;
    gen.vae_tiling_params.tile_size_x = params->vae_tile_size;
    gen.vae_tiling_params.tile_size_y = params->vae_tile_size;
    gen.vae_tiling_params.target_overlap = params->vae_tile_overlap;
  }

  // The sampler reports its actual sigma intervals, including truncated img2img.
  g_active = ActiveGeneration{progress, preview, user_data, ctx, false};
  sd_set_progress_callback(progress ? forward_progress : nullptr, nullptr);
  if (preview && ctx->preview_interval > 0) {
    sd_set_preview_callback(forward_preview, PREVIEW_PROJ, ctx->preview_interval,
                            /*denoised=*/true, /*noisy=*/false, nullptr);
  } else {
    sd_set_preview_callback(nullptr, PREVIEW_NONE, 0, false, false, nullptr);
  }

  sd_image_t *images = nullptr;
  int image_count = 0;
  bool ok = false;
  auto clear_generation_callbacks = [&]() {
    // These callbacks point at the stack-owned ActiveGeneration/Callbacks state.
    // Always unregister them before engine_generate returns or unwinds.
    sd_set_progress_callback(nullptr, nullptr);
    sd_set_preview_callback(nullptr, PREVIEW_NONE, 0, false, false, nullptr);
  };

  try {
    ok = generate_image(ctx->sd, &gen, &images, &image_count);
  } catch (const std::exception &e) {
    clear_generation_callbacks();
    const bool cancelled = g_active.cancelled;
    g_active = ActiveGeneration{};
    if (cancelled) sd_cancel_generation(ctx->sd, SD_CANCEL_RESET);
    ctx->last_error = std::string("generate_image exception: ") + e.what();
    if (g_log_cb) g_log_cb(SD_LOG_ERROR, ctx->last_error.c_str(), g_log_user_data);
    if (images) free_sd_images(images, std::max(0, image_count));
    return false;
  } catch (...) {
    clear_generation_callbacks();
    const bool cancelled = g_active.cancelled;
    g_active = ActiveGeneration{};
    if (cancelled) sd_cancel_generation(ctx->sd, SD_CANCEL_RESET);
    ctx->last_error = "generate_image raised a non-standard native exception";
    if (g_log_cb) g_log_cb(SD_LOG_ERROR, ctx->last_error.c_str(), g_log_user_data);
    if (images) free_sd_images(images, std::max(0, image_count));
    return false;
  }

  clear_generation_callbacks();
  const bool cancelled = g_active.cancelled;
  g_active = ActiveGeneration{};
  // Clear the sticky cancel flag so the context stays usable afterwards.
  if (cancelled) sd_cancel_generation(ctx->sd, SD_CANCEL_RESET);

  // A final DSP synchronize can fail after ggml has reported graph success.
  // Never forward pixels when the backend says the session was lost.
  ctx->htp_lost = htp_session_lost(ctx->htp_dev_name);
  if (ctx->htp_lost || !ok || image_count < 1 || !images || !images[0].data) {
    if (cancelled) {
      ctx->last_error = "cancelled";
    } else if (ctx->htp_lost) {
      ctx->last_error = kHtpSessionLostMsg;
    } else if (ctx->last_error.empty()) {
      ctx->last_error = "generate_image failed (no native error detail was emitted)";
    } else {
      if (!ctx->budget_warning.empty() && ctx->last_error.find("weight preparation") != std::string::npos)
        ctx->last_error = ctx->budget_warning + " | " + ctx->last_error;
      ctx->last_error = "generate_image failed: " + ctx->last_error;
    }
    if (images) free_sd_images(images, std::max(0, image_count));
    return false;
  }

  sd_image_t &image = images[0];
  size_t pixel_count = 0;
  if (!image_pixel_count(image, &pixel_count) ||
      (image.channel != 3 && image.channel != 4)) {
    ctx->last_error = "unsupported generated image dimensions/channels: " +
                      std::to_string(image.width) + "x" +
                      std::to_string(image.height) + "x" +
                      std::to_string(image.channel);
    free_sd_images(images, image_count);
    return false;
  }

  // Transfer the original interleaved allocation. In particular, preserve
  // Qwen Image 2.1's native alpha channel for the core/Kotlin receiver.
  *out_pixels = image.data;
  *out_channels = static_cast<int>(image.channel);
  image.data = nullptr;
  if (out_width) *out_width = static_cast<int>(image.width);
  if (out_height) *out_height = static_cast<int>(image.height);
  free_sd_images(images, image_count);
  return true;
}

void engine_free_image(uint8_t *pixels) { free(pixels); }

const char *engine_last_error(const dit_ctx *ctx) {
  if (!ctx) return g_create_error.c_str();
  return ctx->last_error.c_str();
}

void engine_set_log_callback(dit_log_cb cb, void *user_data) {
  g_log_cb = cb;
  g_log_user_data = user_data;
  sd_set_log_callback(cb ? forward_log : nullptr, nullptr);
}

void engine_set_preview_interval(dit_ctx *ctx, int interval) {
  if (ctx) ctx->preview_interval = interval;
}

const dit_engine_api g_api = {
    DIT_ENGINE_ABI_VERSION,
    engine_create,
    engine_destroy,
    engine_generate,
    engine_free_image,
    engine_last_error,
    engine_set_log_callback,
    engine_set_preview_interval,
};

}  // namespace

extern "C" __attribute__((visibility("default"))) const dit_engine_api *dit_engine_get_api(
    int requested_abi_version) {
  if (requested_abi_version != DIT_ENGINE_ABI_VERSION) return nullptr;
  return &g_api;
}
