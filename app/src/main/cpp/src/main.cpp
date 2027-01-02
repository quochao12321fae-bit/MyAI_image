#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "Config.hpp"
#include "MnnUtils.hpp"
#include "Pipeline.hpp"
#include "PipelineAnima.hpp"
#include "PipelineDit.hpp"
#include "PipelineSd15Cpu.hpp"
#include "PipelineSd15Npu.hpp"
#include "PipelineSdxlMnn.hpp"
#include "QnnRuntime.hpp"
#include "RequestParser.hpp"
#include "SDUtils.hpp"
#include "SafeTensor2MNN.hpp"
#include "TextEncoder.hpp"
#include "Upscaler.hpp"

// QNN Headers
#include "BuildId.hpp"
#include "Logger.hpp"
#include "PAL/GetOpt.hpp"
#include "QnnSampleAppUtils.hpp"

// External Libraries
#include "httplib.h"
#include "json.hpp"

// The server runs exactly one of three fixed model formats, selected by
// --type. Each format implies the full file layout under --model_dir, the
// diffusion backend (MNN vs QNN), and the CLIP pipeline; nothing else is
// configurable per component.
//   sd15cpu: tokenizer.json clip_v2.mnn pos_emb.bin token_emb.bin
//            unet.mnn vae_encoder.mnn vae_decoder.mnn
//   sd15npu: tokenizer.json clip_v2.mnn pos_emb.bin token_emb.bin
//            unet.bin vae_encoder.bin vae_decoder.bin [+resolution patches]
//   sdxl:    tokenizer.json clip.mnn pos_emb.bin token_emb.bin clip_2.mnn
//            pos_emb_2.bin token_emb_2.bin unet.bin vae_encoder.bin
//            vae_decoder.bin
//   anima:   tokenizer.json tokenizer_t5.json token_emb.bin clip.bin
//            unet_part1.bin unet_part2.bin vae_decoder.bin
//            [vae_encoder.bin] (optional; enables img2img/inpaint)
//   zimage/klein: tokenizer.json dit.safetensors llm.gguf vae.safetensors
//   qwen21:  tokenizer.json dit.safetensors llm.gguf llm_vision.gguf vae.safetensors
//   krea2turbo: tokenizer.json dit.gguf llm.gguf llm_vision.gguf vae.safetensors
// SD15/SDXL CLIP runs on MNN (CPU); Anima's CLIP (clip.bin) runs on QNN/HTP
// (the C++ side still does the qwen token_emb lookup -> input_embedding).
struct ServerOptions {
  enum class ModelType {
    kSd15Cpu,
    kSd15Npu,
    kSdxl,
    kSdxlMnn,
    kAnima,
    kCustom,
    kZImage,
    kFlux2Klein,
    kFlux3Klein,
    kQwenImage21,
    kKrea2Turbo,
  };

  int port = 8081;
  std::string listen_address = "127.0.0.1";
  ModelType type = ModelType::kSd15Npu;
  std::string model_dir;
  std::string lib_dir;
  // Optional second library directory for DiT processes: --lib_dir keeps
  // pointing at libdit_engine.so while this one supplies the QNN runtime used
  // by the shared /upscale endpoint.
  std::string qnn_lib_dir;
  std::string patch_path;
  std::string safety_checker_path;
  float nsfw_threshold = 0.5f;
  bool use_v_pred = false;
  // Modular pipelines skip their separate VAE encoder; DiT uses a monolithic
  // VAE file, so the same switch gates img2img/inpaint requests there.
  bool no_img2img = false;
  bool lowram = false;
  bool anima_seq_dit = false;  // (anima+lowram) never co-resident DiT halves
  bool upscaler_mode = false;
  bool convert_mode = false;
  // Run all three DiT modules on the Hexagon NPU. The Android catalog only
  // exposes these models on the SM8750-and-newer devices validated upstream.
  std::string dit_backend = "diffusion=HTP0,te=HTP0,vae=HTP0";
  // ConvRot W4A4 packages use a separate diffusion weight file and keep TE on disk.
  bool dit_convrot = false;
  // Load a component lazily and discard its parameters at runner_end(). This
  // keeps TE, DiT and VAE weights from remaining co-resident between stages;
  // intra-component segment prefetch remains enabled for throughput.
  std::string dit_params_backend = "all=disk";
  int dit_threads = 4;
  int dit_vae_tile_size = 64;
  bool convert_clip_skip_2 = false;

  bool isSdxl() const { return type == ModelType::kSdxl || type == ModelType::kSdxlMnn; }
  bool isAnima() const { return type == ModelType::kAnima; }
  bool isMnn() const { return type == ModelType::kSd15Cpu || type == ModelType::kSdxlMnn; }
  // DiT formats served by libdit_engine.so: no fixed canvas, no QNN contexts.
  bool isDit() const {
    return type == ModelType::kCustom || type == ModelType::kZImage || type == ModelType::kFlux2Klein ||
           type == ModelType::kFlux3Klein || type == ModelType::kQwenImage21 ||
           type == ModelType::kKrea2Turbo;
  }
};

static void showHelp() {
  std::cout
      << "Usage:\n"
         "  stable_diffusion_core --type "
         "<sd15cpu|sd15npu|sdxl|sdxlmnn|anima|zimage|klein|flux3klein|qwen21|krea2turbo> "
         "--model_dir <dir> [--lib_dir <dir>] [options]\n"
         "  stable_diffusion_core --upscaler_mode [--lib_dir <dir>] "
         "[options]\n"
         "  stable_diffusion_core --convert <dir> [--clip_skip_2]\n"
         "\n"
         "Modes:\n"
         "  --type <type>          Model format: sd15cpu (MNN), sd15npu "
         "(QNN), sdxl (QNN), sdxlmnn (MNN), anima (QNN), "
         "zimage/klein/flux3klein/qwen21/krea2turbo "
         "(DiT engine)\n"
         "  --upscaler_mode        Upscale-only server, no diffusion model\n"
         "  --convert <dir>        Convert model.safetensors in <dir> to MNN "
         "and exit\n"
         "\n"
         "Paths:\n"
         "  --model_dir <dir>      Directory with the fixed per-type model "
         "files\n"
         "  --lib_dir <dir>        Directory with libQnnHtp.so / "
         "libQnnSystem.so (QNN types), or libdit_engine.so (DiT)\n"
         "  --qnn_lib_dir <dir>    QNN runtime directory for upscaling from a "
         "DiT process\n"
         "  --patch <file>         zstd resolution patch for unet.bin "
         "(sd15npu)\n"
         "  --safety_checker <f>   NSFW checker MNN model\n"
         "\n"
         "Options:\n"
         "  --port <n>             HTTP port (default 8081)\n"
         "  --listen_all           Listen on 0.0.0.0 instead of 127.0.0.1\n"
         "  --no_img2img           Disable img2img/inpaint; modular backends\n"
         "                         also skip the VAE encoder\n"
         "  --use_v_pred           v-prediction model\n"
         "  --lowram               (sdxl/anima) load/release models per stage\n"
         "  --anima_seq_dit        (anima+lowram) never keep both DiT halves "
         "resident; for 12GB devices\n"
         "  --dit_convrot          Use dit-convrot.safetensors and keep TE on disk\n"
         "  --clip_skip_2          (convert) export CLIP with skip 2\n"
         "  --log_level <n>        QNN log level\n"
         "  --version              Print QNN SDK build id\n"
         "  --help                 Show this help\n";
}

static void showHelpAndExit(std::string &&error) {
  std::cerr << "ERROR: " << error << "\n";
  showHelp();
  std::exit(EXIT_FAILURE);
}

static ServerOptions processCommandLine(int argc, char **argv) {
  using namespace qnn::tools;
  enum OPTIONS {
    OPT_HELP = 0,
    OPT_VERSION,
    OPT_TYPE,
    OPT_MODEL_DIR,
    OPT_LIB_DIR,
    OPT_QNN_LIB_DIR,
    OPT_PORT,
    OPT_LISTEN_ALL,
    OPT_NO_IMG2IMG,
    OPT_USE_V_PRED,
    OPT_SAFETY_CHECKER,
    OPT_CONVERT,
    OPT_CONVERT_CLIP_SKIP_2,
    OPT_PATCH,
    OPT_UPSCALER_MODE,
    OPT_LOWRAM,
    OPT_ANIMA_SEQ_DIT,
    OPT_DIT_CONVROT,
    OPT_LOG_LEVEL
  };
  static struct pal::Option s_longOptions[] = {
      {"help", pal::no_argument, NULL, OPT_HELP},
      {"version", pal::no_argument, NULL, OPT_VERSION},
      {"type", pal::required_argument, NULL, OPT_TYPE},
      {"model_dir", pal::required_argument, NULL, OPT_MODEL_DIR},
      {"lib_dir", pal::required_argument, NULL, OPT_LIB_DIR},
      {"qnn_lib_dir", pal::required_argument, NULL, OPT_QNN_LIB_DIR},
      {"port", pal::required_argument, NULL, OPT_PORT},
      {"listen_all", pal::no_argument, NULL, OPT_LISTEN_ALL},
      {"no_img2img", pal::no_argument, NULL, OPT_NO_IMG2IMG},
      {"use_v_pred", pal::no_argument, NULL, OPT_USE_V_PRED},
      {"safety_checker", pal::required_argument, NULL, OPT_SAFETY_CHECKER},
      {"convert", pal::required_argument, NULL, OPT_CONVERT},
      {"clip_skip_2", pal::no_argument, NULL, OPT_CONVERT_CLIP_SKIP_2},
      {"patch", pal::required_argument, NULL, OPT_PATCH},
      {"upscaler_mode", pal::no_argument, NULL, OPT_UPSCALER_MODE},
      {"lowram", pal::no_argument, NULL, OPT_LOWRAM},
      {"anima_seq_dit", pal::no_argument, NULL, OPT_ANIMA_SEQ_DIT},
      {"dit_convrot", pal::no_argument, NULL, OPT_DIT_CONVROT},
      {"log_level", pal::required_argument, NULL, OPT_LOG_LEVEL},
      {NULL, 0, NULL, 0}};

  ServerOptions opts;
  std::string typeStr;
  QnnLog_Level_t logLevel = QNN_LOG_LEVEL_ERROR;
  int longIndex = 0, opt = 0;
  while ((opt = pal::getOptLongOnly(argc, argv, "", s_longOptions,
                                    &longIndex)) != -1) {
    switch (opt) {
      case OPT_HELP:
        showHelp();
        std::exit(EXIT_SUCCESS);
        break;
      case OPT_VERSION:
        std::cout << "QNN SDK " << qnn::tools::getBuildId() << "\n";
        std::exit(EXIT_SUCCESS);
        break;
      case OPT_TYPE:
        typeStr = pal::g_optArg;
        break;
      case OPT_MODEL_DIR:
        opts.model_dir = pal::g_optArg;
        break;
      case OPT_LIB_DIR:
        opts.lib_dir = pal::g_optArg;
        break;
      case OPT_QNN_LIB_DIR:
        opts.qnn_lib_dir = pal::g_optArg;
        break;
      case OPT_PORT:
        opts.port = std::stoi(pal::g_optArg);
        break;
      case OPT_LISTEN_ALL:
        opts.listen_address = "0.0.0.0";
        break;
      case OPT_NO_IMG2IMG:
        opts.no_img2img = true;
        break;
      case OPT_USE_V_PRED:
        opts.use_v_pred = true;
        break;
      case OPT_SAFETY_CHECKER:
        opts.safety_checker_path = pal::g_optArg;
        break;
      case OPT_CONVERT:
        opts.convert_mode = true;
        opts.model_dir = pal::g_optArg;
        break;
      case OPT_CONVERT_CLIP_SKIP_2:
        opts.convert_clip_skip_2 = true;
        break;
      case OPT_PATCH:
        opts.patch_path = pal::g_optArg;
        break;
      case OPT_UPSCALER_MODE:
        opts.upscaler_mode = true;
        break;
      case OPT_LOWRAM:
        opts.lowram = true;
        break;
      case OPT_ANIMA_SEQ_DIT:
        opts.anima_seq_dit = true;
        break;
      case OPT_DIT_CONVROT:
        opts.dit_convrot = true;
        break;
      case OPT_LOG_LEVEL:
        logLevel = sample_app::parseLogLevel(pal::g_optArg);
        if (logLevel != QNN_LOG_LEVEL_MAX) {
          if (!qnn::log::setLogLevel(logLevel))
            showHelpAndExit("Unable to set log level.");
        }
        break;
      default:
        showHelpAndExit("Invalid argument passed.");
    }
  }

  if (opts.upscaler_mode || opts.convert_mode) return opts;

  if (typeStr == "sd15cpu")
    opts.type = ServerOptions::ModelType::kSd15Cpu;
  else if (typeStr == "sdxlmnn")
    opts.type = ServerOptions::ModelType::kSdxlMnn;
  else if (typeStr == "sdxl")
    opts.type = ServerOptions::ModelType::kSdxl;
  else if (typeStr == "sd15npu")
    opts.type = ServerOptions::ModelType::kSd15Npu;
  else if (typeStr == "anima")
    opts.type = ServerOptions::ModelType::kAnima;
  else if (typeStr == "customhtp") {
    opts.type = ServerOptions::ModelType::kCustom;
    // Each embedded backend runs in a separate process.
    if (setenv("MYAI_REQUIRE_HTP", "1", 1) != 0)
      showHelpAndExit("Cannot configure Hexagon checkpoint");
    opts.dit_backend = "diffusion=HTP0,te=HTP0,vae=HTP0";
    opts.dit_params_backend = "all=disk";
  } else if (typeStr == "custom" || typeStr == "customcpu") {
    opts.type = ServerOptions::ModelType::kCustom;
    if (typeStr == "customcpu") opts.dit_backend = "all=CPU";
  } else if (typeStr == "zimage")
    opts.type = ServerOptions::ModelType::kZImage;
  else if (typeStr == "klein")
    opts.type = ServerOptions::ModelType::kFlux2Klein;
  else if (typeStr == "flux3klein")
    opts.type = ServerOptions::ModelType::kFlux3Klein;
  else if (typeStr == "qwen21")
    opts.type = ServerOptions::ModelType::kQwenImage21;
  else if (typeStr == "krea2turbo")
    opts.type = ServerOptions::ModelType::kKrea2Turbo;
  else
    showHelpAndExit(typeStr.empty() ? "Missing --type"
                                    : "Invalid --type: " + typeStr);
  if (opts.model_dir.empty()) showHelpAndExit("Missing --model_dir");
  return opts;
}

// Converts model.safetensors (plus any lora.N.safetensors next to it) in the
// model directory to MNN format, then exits.
static void runConvertMode(const ServerOptions &opts) {
  if (!std::filesystem::exists(opts.model_dir)) {
    showHelpAndExit("Model directory does not exist: " + opts.model_dir);
  }
  std::string model_name = "model.safetensors";
  auto model_path = std::filesystem::path(opts.model_dir) / model_name;
  if (!std::filesystem::exists(model_path)) {
    showHelpAndExit("Model file does not exist");
  }

  std::vector<std::string> loras;
  std::vector<float> lora_weights;
  for (int i = 1;; ++i) {
    std::string lora_filename = "lora." + std::to_string(i) + ".safetensors";
    auto lora_path = std::filesystem::path(opts.model_dir) / lora_filename;
    if (!std::filesystem::exists(lora_path)) {
      break;
    }
    loras.push_back(lora_filename);

    std::string weight_filename = "lora." + std::to_string(i) + ".weight";
    auto weight_path = std::filesystem::path(opts.model_dir) / weight_filename;
    float weight = 1.0f;

    if (std::filesystem::exists(weight_path)) {
      std::ifstream weight_file(weight_path);
      if (weight_file.is_open()) {
        weight_file >> weight;
        weight_file.close();
      }
    }
    lora_weights.push_back(weight);
  }

  generateMNNModels(opts.model_dir, model_name, opts.convert_clip_skip_2, loras,
                    lora_weights);
}

// Verifies the fixed per-type file layout under --model_dir and constructs
// the matching pipeline (not yet initialized).
static std::unique_ptr<Pipeline> createPipeline(const ServerOptions &opts,
                                                TextEncoder &text_encoder) {
  const std::filesystem::path dir(opts.model_dir);
  const bool sdxl = opts.isSdxl();
  const bool anima = opts.isAnima();

  // DiT models: the engine reads the weights itself, so the core
  // only checks that the package is complete and hands over the paths. The
  // engine .so ships in the APK's native library directory. Its FastRPC skels
  // are copied from assets into the shared runtime directory at app startup.
  if (opts.isDit()) {
    if (opts.type == ServerOptions::ModelType::kCustom) {
      const auto primary = std::filesystem::exists(dir / "dit.safetensors")
          ? dir / "dit.safetensors" : dir / "checkpoint.safetensors";
      return std::make_unique<PipelineDit>(
          text_encoder, opts.model_dir,
          (std::filesystem::path(opts.lib_dir) / "libdit_engine.so").string(),
          primary.string(), "", "", "", DIT_MODEL_CUSTOM, opts.dit_backend,
          opts.dit_params_backend, opts.dit_threads, opts.dit_vae_tile_size, !opts.no_img2img);
    }
    std::string dit_path =
        (dir / (opts.dit_convrot ? "dit-convrot.safetensors" : "dit.safetensors"))
            .string();
    // Some current upstream packages (including FLUX.2 Klein 9B) use GGUF.
    if (!opts.dit_convrot && !std::filesystem::exists(dit_path))
      dit_path = (dir / "dit.gguf").string();
    std::string llm_path = (dir / "llm.gguf").string();
    std::string llm_vision_path =
        (opts.type == ServerOptions::ModelType::kQwenImage21 ||
         opts.type == ServerOptions::ModelType::kKrea2Turbo)
            ? (dir / "llm_vision.gguf").string()
            : "";
    std::string vae_path = (dir / "vae.safetensors").string();
    for (const auto &p : {dit_path, llm_path, vae_path}) {
      if (!std::filesystem::exists(p)) showHelpAndExit("File not found: " + p);
    }
    if (!llm_vision_path.empty() && !std::filesystem::exists(llm_vision_path))
      showHelpAndExit("File not found: " + llm_vision_path);
    if (opts.lib_dir.empty()) showHelpAndExit("Missing --lib_dir for DiT");
    const std::string engine_path =
        (std::filesystem::path(opts.lib_dir) / "libdit_engine.so").string();
    if (!std::filesystem::exists(engine_path))
      showHelpAndExit("DiT engine not installed: " + engine_path);
    const dit_model_kind kind =
        opts.type == ServerOptions::ModelType::kZImage
            ? DIT_MODEL_Z_IMAGE
            : opts.type == ServerOptions::ModelType::kFlux2Klein
                  ? DIT_MODEL_FLUX2_KLEIN
                  : opts.type == ServerOptions::ModelType::kFlux3Klein
                  ? DIT_MODEL_FLUX3_KLEIN
                  : opts.type == ServerOptions::ModelType::kKrea2Turbo
                        ? DIT_MODEL_KREA_2_TURBO
                        : DIT_MODEL_QWEN_IMAGE_2_1;
    return std::make_unique<PipelineDit>(
        text_encoder, opts.model_dir, engine_path, dit_path, llm_path,
        llm_vision_path, vae_path, kind, opts.dit_backend,
        opts.dit_convrot ? "te=disk" : opts.dit_params_backend,
        opts.dit_threads, opts.dit_vae_tile_size, !opts.no_img2img);
  }

  // Anima: Qwen "CLIP" (clip.bin, QNN) + split DiT (unet_part1/2.bin) + 16-ch
  // VAE. The Qwen text encoder uses RoPE internally, so there is no
  // pos_emb.bin.
  if (anima) {
    std::string clip_path = (dir / "clip.bin").string();
    std::string unet_part1_path = (dir / "unet_part1.bin").string();
    std::string unet_part2_path = (dir / "unet_part2.bin").string();
    std::string vae_decoder_path = (dir / "vae_decoder.bin").string();
    std::string vae_encoder_path =
        opts.no_img2img ? "" : (dir / "vae_encoder.bin").string();

    std::vector<std::string> required = {
        (dir / "tokenizer.json").string(),
        (dir / "tokenizer_t5.json").string(),
        clip_path,
        unet_part1_path,
        unet_part2_path,
        vae_decoder_path,
        (dir / "token_emb.bin").string(),
    };
    if (!vae_encoder_path.empty()) required.push_back(vae_encoder_path);
    for (const auto &p : required) {
      if (!std::filesystem::exists(p)) showHelpAndExit("File not found: " + p);
    }
    return std::make_unique<PipelineAnima>(
        text_encoder, opts.model_dir, clip_path, unet_part1_path,
        unet_part2_path, vae_decoder_path, vae_encoder_path, opts.lowram,
        opts.anima_seq_dit);
  }

  const std::string ext = opts.isMnn() ? ".mnn" : ".bin";
  std::string clip_path = (dir / (sdxl ? "clip.mnn" : "clip_v2.mnn")).string();
  std::string clip2_path = sdxl ? (dir / "clip_2.mnn").string() : "";
  std::string unet_path = (dir / ("unet" + ext)).string();
  std::string vae_decoder_path = (dir / ("vae_decoder" + ext)).string();
  std::string vae_encoder_path =
      opts.no_img2img ? "" : (dir / ("vae_encoder" + ext)).string();

  std::vector<std::string> required = {
      (dir / "tokenizer.json").string(),
      clip_path,
      unet_path,
      vae_decoder_path,
      (dir / "pos_emb.bin").string(),
      (dir / "token_emb.bin").string(),
  };
  if (!vae_encoder_path.empty()) required.push_back(vae_encoder_path);
  if (sdxl) {
    required.push_back(clip2_path);
    required.push_back((dir / "pos_emb_2.bin").string());
    required.push_back((dir / "token_emb_2.bin").string());
  }
  for (const auto &p : required) {
    if (!std::filesystem::exists(p)) showHelpAndExit("File not found: " + p);
  }

  switch (opts.type) {
    case ServerOptions::ModelType::kSd15Cpu:
      return std::make_unique<PipelineSd15Cpu>(
          text_encoder, opts.model_dir, clip_path, unet_path, vae_decoder_path,
          vae_encoder_path, opts.use_v_pred);
    case ServerOptions::ModelType::kSd15Npu:
      return std::make_unique<PipelineSd15Npu>(
          text_encoder, opts.model_dir, clip_path, unet_path, vae_decoder_path,
          vae_encoder_path, opts.patch_path, opts.use_v_pred);
    case ServerOptions::ModelType::kSdxlMnn:
      return std::make_unique<PipelineSdxlMnn>(
          text_encoder, opts.model_dir, clip_path, clip2_path, unet_path,
          vae_decoder_path, vae_encoder_path, opts.use_v_pred, opts.lowram);
    case ServerOptions::ModelType::kSdxl:
    default:
      return std::make_unique<PipelineSdxl>(
          text_encoder, opts.model_dir, clip_path, clip2_path, unet_path,
          vae_decoder_path, vae_encoder_path, opts.use_v_pred, opts.lowram);
  }
}

// Encodes the final image per the requested wire format and wraps it base64.
static std::string encodeResultImage(const GenerationResult &result,
                                     const std::string &format) {
  if (format == "jpeg") {
    auto jpeg = encodeJPEG(result.image_data, result.width, result.height, 95,
                           result.channels);
    return base64_encode(jpeg);
  }
  if (format == "png") {
    auto png = encodePNG(result.image_data, result.width, result.height,
                         result.channels);
    return base64_encode(png);
  }
  return base64_encode(result.image_data);
}

// Serializes accelerator work. Besides sharing pipeline state, DiT generation
// and QNN upscaling must not compete for HTP memory in the same process.
static std::mutex g_generation_mutex;

static void registerGenerateEndpoint(httplib::Server &svr, Pipeline *pipeline) {
  svr.Post("/generate", [pipeline](const httplib::Request &request,
                                   httplib::Response &res) {
    try {
      auto json = nlohmann::json::parse(request.body);
      auto req = std::make_shared<GenerationRequest>(parseGenerationRequest(
          json, pipeline->isSdxl(), pipeline->isAnima(),
          pipeline->supportsImg2Img(), pipeline->supportsReferenceEditing(),
          pipeline->supportsUltrafix()));

      std::cout << "Req Rcvd: P:" << req->prompt
                << " NP:" << req->negative_prompt << " S:" << req->steps
                << " CFG:" << req->cfg << " Seed:" << req->seed
                << " Size:" << req->width << "x" << req->height
                << " Img2Img:" << req->img2img << " Mask:" << req->has_mask
                << " Ultrafix:" << req->ultrafix
                << " Denoise:" << req->denoise_strength
                << " ShowProcess:" << req->show_diffusion_process
                << " Stride:" << req->show_diffusion_stride << std::endl;
      res.set_header("Content-Type", "text/event-stream");
      res.set_header("Cache-Control", "no-cache");
      res.set_header("Connection", "keep-alive");
      res.set_chunked_content_provider(
          "text/event-stream",
          [pipeline, req](intptr_t, httplib::DataSink &sink) -> bool {
            try {
              std::lock_guard<std::mutex> generation_lock(g_generation_mutex);
              auto result = pipeline->generate(
                  *req, [&sink, &req](int s, int t, const std::string &img) {
                    nlohmann::json p = {
                        {"type", "progress"}, {"step", s}, {"total_steps", t}};
                    if (s > 0 && s <= t) p["sampling"] = true;
                    if (!img.empty()) {
                      p["image"] = img;
                      p["format"] = req->preview_format;
                    }
                    std::string ev =
                        "event: progress\ndata: " + p.dump() + "\n\n";
                    // A failed write means the client hung up (cancelled).
                    // Abort the generation right away instead of burning
                    // NPU/CPU on a result nobody will receive.
                    if (!sink.is_writable() ||
                        !sink.write(ev.c_str(), ev.size()))
                      throw std::runtime_error(
                          "Client disconnected, generation aborted");
                  });
              auto enc_start = std::chrono::high_resolution_clock::now();
              std::string enc_img =
                  encodeResultImage(result, req->output_format);
              auto enc_end = std::chrono::high_resolution_clock::now();
              std::cout
                  << "Enc time: "
                  << std::chrono::duration_cast<std::chrono::milliseconds>(
                         enc_end - enc_start)
                         .count()
                  << "ms\n";
              nlohmann::json c = {
                  {"type", "complete"},
                  {"format", req->output_format},
                  {"seed", req->seed},
                  {"width", result.width},
                  {"height", result.height},
                  {"channels", result.channels},
                  {"generation_time_ms", result.generation_time_ms},
                  {"first_step_time_ms", result.first_step_time_ms}};
              c["image"] = std::move(enc_img);
              std::string ev = "event: complete\ndata: " + c.dump() + "\n\n";
              c.clear(); // Release the encoded image before the potentially blocking send.
              auto send_start = std::chrono::high_resolution_clock::now();
              const bool complete_sent =
                  sink.is_writable() && sink.write(ev.c_str(), ev.size());
              auto send_end = std::chrono::high_resolution_clock::now();
              std::cout
                  << "Image send time: "
                  << std::chrono::duration_cast<std::chrono::milliseconds>(
                         send_end - send_start)
                         .count()
                  << "ms, size: " << ev.size()
                  << " bytes, sink_write=" << (complete_sent ? "ok" : "failed")
                  << "\\n";
              if (!complete_sent) {
                throw std::runtime_error(
                    "Client disconnected or chunked write failed while sending complete event");
              }
              sink.done();
              return true;
            } catch (const std::exception &e) {
              nlohmann::json err = {{"type", "error"}, {"message", e.what()}};
              std::string ev = "event: error\ndata: " + err.dump() + "\n\n";
              // Complete the chunked response cleanly after sending the SSE error.
              // Returning false makes cpp-httplib abort write_content_chunked before
              // it emits the terminating zero-length chunk, which the Android client
              // then reports as EOF while parsing the next chunk size.
              const bool error_sent = sink.is_writable() &&
                                      sink.write(ev.c_str(), ev.size());
              sink.done();
              std::cerr << "Generate stream failed: " << e.what()
                        << "; error_event_sent=" << error_sent << std::endl;
              // sink.done() marks the provider as finished. Return true so
              // cpp-httplib exits its provider loop normally and writes the
              // final HTTP chunk terminator.
              return true;
            } catch (...) {
              const std::string message =
                  "Unknown non-standard exception escaped native generation";
              nlohmann::json err = {{"type", "error"}, {"message", message}};
              const std::string ev =
                  "event: error\ndata: " + err.dump() + "\n\n";
              const bool error_sent = sink.is_writable() &&
                                      sink.write(ev.c_str(), ev.size());
              sink.done();
              std::cerr << message
                        << "; error_event_sent=" << error_sent << std::endl;
              return true;
            }
          });
    } catch (const nlohmann::json::parse_error &e) {
      nlohmann::json err = {
          {"error",
           {{"message", "Invalid JSON: " + std::string(e.what())},
            {"type", "request_error"}}}};
      res.status = 400;
      res.set_content(err.dump(), "application/json");
    } catch (const std::invalid_argument &e) {
      nlohmann::json err = {
          {"error",
           {{"message", "Invalid Arg: " + std::string(e.what())},
            {"type", "request_error"}}}};
      res.status = 400;
      res.set_content(err.dump(), "application/json");
    } catch (const std::exception &e) {
      nlohmann::json err = {
          {"error",
           {{"message", "Server Err: " + std::string(e.what())},
            {"type", "server_error"}}}};
      res.status = 500;
      res.set_content(err.dump(), "application/json");
    } catch (...) {
      nlohmann::json err = {
          {"error",
           {{"message", "Unknown non-standard exception while preparing generation"},
            {"type", "server_error"}}}};
      res.status = 500;
      res.set_content(err.dump(), "application/json");
    }
  });
}

// Binary protocol upscale endpoint - optimized for performance.
namespace {
std::atomic<int> g_upscale_tiles_done{0};
std::atomic<int> g_upscale_tiles_total{0};
std::atomic<bool> g_upscale_active{false};

// Keep one QNN context resident in the dedicated upscale process. The first
// request pays model initialization; subsequent requests using the same DLC
// reuse the loaded graph instead of rebuilding the Hexagon context each time.
std::unique_ptr<QnnModel> g_cached_upscaler_model;
std::string g_cached_upscaler_path;

QnnModel &getOrLoadCachedUpscaler(const std::string &modelPath,
                                  bool isDlcModel) {
  if (g_cached_upscaler_model && g_cached_upscaler_path == modelPath)
    return *g_cached_upscaler_model;

  // Changing the selected model releases the previous context before loading
  // the new one, so two large upscalers never remain resident together.
  g_cached_upscaler_model.reset();
  g_cached_upscaler_path.clear();
  auto candidate = qnn_runtime::createModel(modelPath, "upscaler");
  if (!candidate) {
    throw std::runtime_error("Failed to create upscaler model from: " + modelPath);
  }
  const auto status = isDlcModel
      ? qnn_runtime::initializeApp("Upscaler", candidate, nullptr, 0, modelPath)
      : qnn_runtime::initializeApp("Upscaler", candidate);
  if (status != EXIT_SUCCESS) {
    candidate.reset();
    throw std::runtime_error("Failed to initialize upscaler model");
  }
  g_cached_upscaler_path = modelPath;
  g_cached_upscaler_model = std::move(candidate);
  QNN_INFO("Upscaler context loaded and cached: %s", modelPath.c_str());
  return *g_cached_upscaler_model;
}

struct UpscaleProgressRequestScope {
  UpscaleProgressRequestScope() {
    g_upscale_tiles_done.store(0, std::memory_order_relaxed);
    g_upscale_tiles_total.store(0, std::memory_order_relaxed);
    g_upscale_active.store(true, std::memory_order_release);
  }
  ~UpscaleProgressRequestScope() {
    g_upscale_active.store(false, std::memory_order_release);
  }
};
}  // namespace

static void registerUpscaleEndpoint(httplib::Server &svr) {
  // The UI may warm an already-installed DLC as soon as the user selects it.
  // This moves the long QNN context creation out of the actual image operation.
  svr.Post("/upscale/prepare", [](const httplib::Request &req, httplib::Response &res) {
    try {
      if (!req.has_header("X-Upscaler-Path"))
        throw std::invalid_argument("Missing 'X-Upscaler-Path' header");
      const std::string modelPath = req.get_header_value("X-Upscaler-Path");
      if (modelPath.size() < 4) {
        res.status = 200;
        res.set_content(R"({"prepared":false,"reason":"unsupported_model"})", "application/json");
        return;
      }
      std::string extension = modelPath.substr(modelPath.size() - 4);
      std::transform(extension.begin(), extension.end(), extension.begin(), ::tolower);
      if (extension == ".mnn") {
        res.status = 200;
        res.set_content(R"({"prepared":false,"reason":"mnn_loads_on_request"})", "application/json");
        return;
      }
      const bool isDlcModel = extension == ".dlc";
      std::unique_lock<std::mutex> lock(g_generation_mutex);
      if (!qnn_runtime::isInitialized())
        throw std::runtime_error("QNN runtime is not initialized for upscaling");
      (void)getOrLoadCachedUpscaler(modelPath, isDlcModel);
      res.status = 200;
      res.set_content(R"({"prepared":true})", "application/json");
    } catch (const std::exception &e) {
      nlohmann::json err = {{"error", {{"message", e.what()}}}};
      res.status = 500;
      res.set_content(err.dump(), "application/json");
    }
  });

  // Release a warmed context before another generation task needs HTP memory.
  svr.Post("/upscale/release", [](const httplib::Request &, httplib::Response &res) {
    std::unique_lock<std::mutex> lock(g_generation_mutex);
    g_cached_upscaler_model.reset();
    g_cached_upscaler_path.clear();
    res.status = 200;
    res.set_content(R"({"released":true})", "application/json");
  });

  svr.Get("/upscale_progress", [](const httplib::Request &, httplib::Response &res) {
    nlohmann::json status = {
        {"active", g_upscale_active.load(std::memory_order_acquire)},
        {"completed_tiles", g_upscale_tiles_done.load(std::memory_order_relaxed)},
        {"total_tiles", g_upscale_tiles_total.load(std::memory_order_relaxed)}
    };
    res.status = 200;
    res.set_content(status.dump(), "application/json");
  });

  svr.Post("/upscale", [](const httplib::Request &req, httplib::Response &res) {
    UpscaleProgressRequestScope progressScope;
    std::unique_ptr<QnnModel> tempUpscalerApp = nullptr;
    std::unique_lock<std::mutex> inference_lock;

    try {
      if (!req.has_header("X-Image-Width")) {
        throw std::invalid_argument("Missing 'X-Image-Width' header");
      }
      if (!req.has_header("X-Image-Height")) {
        throw std::invalid_argument("Missing 'X-Image-Height' header");
      }
      if (!req.has_header("X-Upscaler-Path")) {
        throw std::invalid_argument("Missing 'X-Upscaler-Path' header");
      }

      int original_width = std::stoi(req.get_header_value("X-Image-Width"));
      int original_height = std::stoi(req.get_header_value("X-Image-Height"));
      std::string upscaler_path = req.get_header_value("X-Upscaler-Path");

      // Check if use_opencl header is present (for MNN models).
      bool use_opencl = false;
      if (req.has_header("X-Use-OpenCL")) {
        std::string opencl_str = req.get_header_value("X-Use-OpenCL");
        use_opencl = (opencl_str == "true" || opencl_str == "1");
      }
      const bool cache_qnn_model = req.has_header("X-Upscaler-Cache") &&
          (req.get_header_value("X-Upscaler-Cache") == "true" ||
           req.get_header_value("X-Upscaler-Cache") == "1");

      // Determine model type based on file extension.
      bool is_mnn_model = false;
      bool is_dlc_model = false;
      if (upscaler_path.size() >= 4) {
        std::string ext = upscaler_path.substr(upscaler_path.size() - 4);
        std::transform(ext.begin(), ext.end(), ext.begin(), ::tolower);
        is_mnn_model = (ext == ".mnn");
        is_dlc_model = (ext == ".dlc");
      }

      QNN_INFO("Binary upscale request: %dx%d, upscaler: %s, type: %s%s",
               original_width, original_height, upscaler_path.c_str(),
               is_mnn_model ? "MNN" : "QNN",
               is_mnn_model && use_opencl ? " (OpenCL)" : "");

      if (!is_mnn_model && !qnn_runtime::isInitialized()) {
        throw std::runtime_error(
            "QNN runtime is not initialized for upscaling");
      }

      // Keep QNN upscaling and generation mutually exclusive. A dedicated
      // upscaler process keeps its selected graph resident between requests;
      // borrowed generation processes explicitly release that cache before
      // the next diffusion request.
      inference_lock = std::unique_lock<std::mutex>(g_generation_mutex);

      std::vector<uint8_t> image_data(req.body.begin(), req.body.end());

      if (image_data.size() != (size_t)original_width * original_height * 3) {
        throw std::invalid_argument(
            "Image data size mismatch. Expected " +
            std::to_string(original_width * original_height * 3) +
            " bytes, got " + std::to_string(image_data.size()) + " bytes");
      }

      // Pre-process: resize if shortest edge < 192.
      const int min_size = 192;
      int process_width = original_width;
      int process_height = original_height;
      std::vector<uint8_t> process_image;

      if (std::min(original_width, original_height) < min_size) {
        QNN_INFO("Image too small (%dx%d), resizing to min edge %d",
                 original_width, original_height, min_size);
        process_image =
            resizeImageToMinSize(image_data, original_width, original_height,
                                 min_size, process_width, process_height);
        QNN_INFO("Resized to %dx%d for processing", process_width,
                 process_height);
      } else {
        process_image = std::move(image_data);
      }

      auto start_time = std::chrono::high_resolution_clock::now();

      xt::xarray<uint8_t> upscaled;

      if (is_mnn_model) {
        upscaled =
            upscaler::upscaleWithMnn(
                process_image, process_width, process_height, upscaler_path,
                use_opencl, [](int completed, int total) {
                  g_upscale_tiles_total.store(total, std::memory_order_relaxed);
                  g_upscale_tiles_done.store(completed, std::memory_order_relaxed);
                });
      } else if (cache_qnn_model) {
        (void)getOrLoadCachedUpscaler(upscaler_path, is_dlc_model);
        upscaled = upscaler::upscaleWithQnn(
            process_image, process_width, process_height, g_cached_upscaler_model,
            [](int completed, int total) {
              g_upscale_tiles_total.store(total, std::memory_order_relaxed);
              g_upscale_tiles_done.store(completed, std::memory_order_relaxed);
            });
      } else {
        tempUpscalerApp = qnn_runtime::createModel(upscaler_path, "upscaler");
        if (!tempUpscalerApp) {
          throw std::runtime_error("Failed to create upscaler model from: " +
                                   upscaler_path);
        }

        auto status = is_dlc_model
                          ? qnn_runtime::initializeApp("Upscaler", tempUpscalerApp,
                                                       nullptr, 0, upscaler_path)
                          : qnn_runtime::initializeApp("Upscaler", tempUpscalerApp);
        if (status != EXIT_SUCCESS) {
          throw std::runtime_error("Failed to initialize upscaler model");
        }

        upscaled = upscaler::upscaleWithQnn(
            process_image, process_width, process_height, tempUpscalerApp,
            [](int completed, int total) {
              g_upscale_tiles_total.store(total, std::memory_order_relaxed);
              g_upscale_tiles_done.store(completed, std::memory_order_relaxed);
            });
      }

      auto end_time = std::chrono::high_resolution_clock::now();
      int duration = std::chrono::duration_cast<std::chrono::milliseconds>(
                         end_time - start_time)
                         .count();

      int upscaled_width = process_width * 4;
      int upscaled_height = process_height * 4;

      // Post-process: resize back to target dimensions if needed.
      int final_width = original_width * 4;
      int final_height = original_height * 4;
      std::vector<uint8_t> final_rgb(upscaled.begin(), upscaled.end());

      if (upscaled_width != final_width || upscaled_height != final_height) {
        QNN_INFO("Resizing output from %dx%d to %dx%d", upscaled_width,
                 upscaled_height, final_width, final_height);
        final_rgb =
            resizeImageToTarget(final_rgb, upscaled_width, upscaled_height,
                                final_width, final_height);
      }

      auto encode_start = std::chrono::high_resolution_clock::now();
      std::vector<uint8_t> output_jpeg =
          encodeJPEG(final_rgb, final_width, final_height, 95);
      auto encode_end = std::chrono::high_resolution_clock::now();
      int encode_duration =
          std::chrono::duration_cast<std::chrono::milliseconds>(encode_end -
                                                                encode_start)
              .count();

      QNN_INFO("Upscaling completed in %d ms: %dx%d -> %dx%d", duration,
               original_width, original_height, final_width, final_height);
      QNN_INFO("JPEG encoding time: %d ms, size: %zu KB", encode_duration,
               output_jpeg.size() / 1024);

      res.status = 200;
      res.set_content(std::string(output_jpeg.begin(), output_jpeg.end()),
                      "image/jpeg");
      res.set_header("X-Output-Width", std::to_string(final_width));
      res.set_header("X-Output-Height", std::to_string(final_height));
      res.set_header("X-Duration-Ms", std::to_string(duration));
      res.set_header("Access-Control-Expose-Headers",
                     "X-Output-Width,X-Output-Height,X-Duration-Ms");

      if (tempUpscalerApp) {
        tempUpscalerApp.reset();
        QNN_INFO("Upscaler model released after non-cached request");
      }

    } catch (const std::invalid_argument &e) {
      tempUpscalerApp.reset();
      nlohmann::json err = {
          {"error",
           {{"message", "Invalid Arg: " + std::string(e.what())},
            {"type", "request_error"}}}};
      res.status = 400;
      res.set_content(err.dump(), "application/json");
    } catch (const std::exception &e) {
      tempUpscalerApp.reset();
      nlohmann::json err = {
          {"error",
           {{"message", "Server Err: " + std::string(e.what())},
            {"type", "server_error"}}}};
      res.status = 500;
      res.set_content(err.dump(), "application/json");
    }
  });
}

static void registerTokenizeEndpoint(httplib::Server &svr,
                                     TextEncoder *text_encoder) {
  svr.Post("/tokenize", [text_encoder](const httplib::Request &req,
                                       httplib::Response &res) {
    try {
      auto json = nlohmann::json::parse(req.body);
      std::string text = json.value("prompt", std::string());
      // Anima counts with the T5 tokenizer against the context length (512),
      // far longer than CLIP's 77.
      const int chunks = text_encoder->max_chunks_ == 0
          ? text_encoder->contextLength(text) / 77 : text_encoder->max_chunks_;
      const int max_len = text_encoder->isAnima() ? anima_text_seq_len
          : chunks * 75 + 2;

      TokenizeInfo info = text_encoder->tokenizeInfo(text, max_len);

      nlohmann::json resp = {{"count", info.count},
                             {"max_length", text_encoder->max_chunks_ == 0 ? 0 : max_len},
                             {"overflow_offset", info.overflow_offset}};
      res.status = 200;
      res.set_content(resp.dump(), "application/json");
    } catch (const std::exception &e) {
      nlohmann::json err = {
          {"error",
           {{"message", std::string(e.what())}, {"type", "tokenize_error"}}}};
      res.status = 400;
      res.set_content(err.dump(), "application/json");
    }
  });
}

int main(int argc, char **argv) {
  if (!qnn::log::initializeLogging()) {
    std::cerr << "ERROR: Init logging failed!\n";
    return EXIT_FAILURE;
  }
  ServerOptions opts = processCommandLine(argc, argv);

  if (opts.convert_mode) {
    runConvertMode(opts);
    return EXIT_SUCCESS;
  }

  std::unique_ptr<TextEncoder> text_encoder;
  std::unique_ptr<Pipeline> pipeline;
  MNN::Interpreter *safety_interpreter = nullptr;
  MNN::Session *safety_session = nullptr;

  if (opts.upscaler_mode) {
    QNN_INFO("Upscaler mode - skipping MNN and QNN model initialization");
    // QNN upscalers need --lib_dir; MNN-only upscaling runs without it.
    if (!opts.lib_dir.empty() && !qnn_runtime::init(opts.lib_dir))
      showHelpAndExit("Failed get QNN system func ptrs.");
  } else {
    const std::filesystem::path model_dir(opts.model_dir);
    const bool fixed_chunks = opts.isSdxl() && !opts.isMnn() &&
        std::ifstream(model_dir / "qnn_context.txt").peek() != std::ifstream::traits_type::eof();
    // The DiT models use the Qwen3 tokenizer with no 77-token chunking, so
    // /tokenize should count the prompt whole like the MNN formats do.
    int max_chunks = (opts.isMnn() || opts.isDit()) ? 0 : 1;
    if (opts.isSdxl()) {
      if (opts.isMnn()) max_chunks = 0;
      else if (fixed_chunks) max_chunks = 3;
      else if (std::filesystem::exists(model_dir / "154.patch"))
        max_chunks = std::filesystem::exists(model_dir / "231.patch") ? 3 : 2;
    }
    const auto model_id = model_dir.filename().string();
    int prompt_chunks = max_chunks;
    if (opts.isSdxl() && !opts.isMnn() && !fixed_chunks) {
      if (model_id == "illustrious_v16" || model_id == "illustrious_v16_dmd2" || model_id == "illustrious_v17")
        prompt_chunks = 4;
      else if (model_id == "cyber_realistic_v10" || model_id == "cyber_realistic_v10_dmd2")
        prompt_chunks = 3;
    }
    text_encoder = std::make_unique<TextEncoder>(opts.isSdxl(), opts.isAnima(), prompt_chunks, fixed_chunks);
    if (prompt_chunks > max_chunks) text_encoder->window_graph_chunks_ = max_chunks;
    try {
      const std::filesystem::path mdir(opts.model_dir);
      if (opts.type != ServerOptions::ModelType::kCustom ||
          std::filesystem::exists(mdir / "tokenizer.json"))
        text_encoder->loadTokenizer((mdir / "tokenizer.json").string());
      // Anima's LLM adapter is fed by a second (T5) tokenizer.
      if (opts.isAnima())
        text_encoder->loadT5Tokenizer((mdir / "tokenizer_t5.json").string());
    } catch (const std::exception &e) {
      std::cerr << "Failed load tokenizer: " << e.what() << std::endl;
      return EXIT_FAILURE;
    }

    pipeline = createPipeline(opts, *text_encoder);
    // The embedding tables and textual inversions belong to the CLIP encoders
    // the core runs itself; a DiT package ships neither, and its text encoder
    // lives inside the engine.
    if (!opts.isDit()) text_encoder->loadEmbeddingTables(opts.model_dir);

    // Textual-inversion embeddings live two levels above the model dir.
    std::filesystem::path embeddingsPath =
        std::filesystem::path(opts.model_dir).parent_path().parent_path() /
        "embeddings";
    if (opts.isDit()) {
      // no-op: see above
    } else if (std::filesystem::exists(embeddingsPath)) {
      try {
        text_encoder->loadTextualInversions(embeddingsPath.string());
        QNN_INFO("Loaded %zu embeddings (SDXL=%d) from %s",
                 text_encoder->embeddingCount(), opts.isSdxl() ? 1 : 0,
                 embeddingsPath.string().c_str());
      } catch (const std::exception &e) {
        QNN_WARN("Failed to load embeddings: %s", e.what());
      }
    } else {
      QNN_INFO("Embeddings directory not found: %s",
               embeddingsPath.string().c_str());
    }

    if (!opts.safety_checker_path.empty()) {
      safety_interpreter =
          createMnnInterpreterMmap(opts.safety_checker_path.c_str());
      if (!safety_interpreter)
        showHelpAndExit("Failed load Safety MNN: " + opts.safety_checker_path);
      MnnSessionOptions safety_opts;
      safety_opts.num_threads = 1;
      safety_session = createMnnSession(safety_interpreter, safety_opts);
      if (!safety_session) {
        QNN_ERROR("Failed create persistent MNN Safety session!");
      } else {
        QNN_INFO("Persistent MNN Safety session created.");
        auto input =
            safety_interpreter->getSessionInput(safety_session, nullptr);
        safety_interpreter->resizeTensor(input, {1, 224, 224, 3});
        safety_interpreter->resizeSession(safety_session);
        safety_interpreter->releaseModel();
      }
      pipeline->setSafetyChecker(safety_interpreter, safety_session,
                                 opts.nsfw_threshold);
    }

    if (!opts.isMnn() && (!opts.isDit() || !opts.qnn_lib_dir.empty())) {
      const std::string &qnn_lib_dir =
          opts.qnn_lib_dir.empty() ? opts.lib_dir : opts.qnn_lib_dir;
      if (qnn_lib_dir.empty()) showHelpAndExit("Missing QNN library directory");
      if (!qnn_runtime::init(qnn_lib_dir))
        showHelpAndExit("Failed get QNN system func ptrs.");
    }

    if (!pipeline->initialize()) {
      std::cerr << "ERROR: Pipeline initialization failed!\n";
      return EXIT_FAILURE;
    }
  }

  // --- HTTP Server ---
  httplib::Server svr;
  // Mobile DiT requests can carry large reference images and multi-megabyte
  // preview/final-image SSE chunks. cpp-httplib defaults socket read/write
  // timeouts to 5 seconds, which is too aggressive for constrained devices.
  // Keep transport waits bounded, but allow slow local consumers to drain.
  svr.set_read_timeout(60);
  svr.set_write_timeout(60);
  svr.set_default_headers({
      {"Access-Control-Allow-Origin", "*"},
      {"Access-Control-Allow-Methods", "GET, POST, OPTIONS"},
      {"Access-Control-Allow-Headers", "Content-Type, Authorization"},
      {"Access-Control-Max-Age", "86400"},
  });
  svr.Options(R"(.*)", [](const httplib::Request &, httplib::Response &res) {
    res.status = 204;
  });
  svr.Get("/health", [](const httplib::Request &, httplib::Response &res) {
    res.status = 200;
  });

  if (pipeline) registerGenerateEndpoint(svr, pipeline.get());
  registerUpscaleEndpoint(svr);
  if (opts.type == ServerOptions::ModelType::kCustom &&
      !std::filesystem::exists(std::filesystem::path(opts.model_dir) / "tokenizer.json")) {
    // The engine owns tokenization. Keep the readiness probe available.
    svr.Post("/tokenize", [](const httplib::Request &, httplib::Response &res) {
      res.set_content(R"({"count":null,"max_length":0,"available":false})", "application/json");
    });
  } else if (text_encoder) registerTokenizeEndpoint(svr, text_encoder.get());

  std::cout << "Server listening on " << opts.listen_address << ":" << opts.port
            << std::endl;
  svr.listen(opts.listen_address.c_str(), opts.port);

  // --- Cleanup ---
  pipeline.reset();
  if (safety_session) safety_interpreter->releaseSession(safety_session);
  delete safety_interpreter;

  return EXIT_SUCCESS;
}
