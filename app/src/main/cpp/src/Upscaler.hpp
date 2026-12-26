#ifndef UPSCALER_HPP
#define UPSCALER_HPP

#include <MNN/Interpreter.hpp>
#include <algorithm>
#include <functional>
#include <iostream>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>
#include <xtensor/xadapt.hpp>
#include <xtensor/xarray.hpp>
#include <xtensor/xbuilder.hpp>
#include <xtensor/xmanipulation.hpp>
#include <xtensor/xmath.hpp>
#include <xtensor/xview.hpp>

#include "Logger.hpp"
#include "MnnUtils.hpp"
#include "QnnModel.hpp"
#include "Tiling.hpp"

namespace upscaler {

constexpr int kTileSize = 192;
constexpr int kOutputTileSize = 768;
constexpr int kMinOverlap = 12;
constexpr int kScaleFactor = 4;

// Shared 4x tiled upscale driver. The default shape preserves existing MNN and
// Local Dream QNN models; Qualcomm DLC models pass their graph's static tile shape.
inline xt::xarray<uint8_t> upscaleTiled(
    const std::vector<uint8_t> &input_image, int width, int height,
    const std::function<void(const std::vector<float> &in,
                             std::vector<float> &out)> &run_tile,
    int tile_size = kTileSize, int min_overlap = kMinOverlap,
    const std::function<void(int, int)> &on_tile_progress = {}) {
  if (tile_size <= 0 || min_overlap < 0 || min_overlap >= tile_size)
    throw std::invalid_argument("Invalid upscaler tile geometry.");
  const int output_tile_size = tile_size * kScaleFactor;
  auto x_coords = calculate_tile_positions(width, tile_size, min_overlap);
  auto y_coords = calculate_tile_positions(height, tile_size, min_overlap);
  int num_tiles_w = x_coords.size();
  int num_tiles_h = y_coords.size();

  int output_w = width * kScaleFactor;
  int output_h = height * kScaleFactor;

  std::vector<int> input_shape = {1, height, width, 3};
  xt::xarray<uint8_t> input_hwc_u8 = xt::adapt(input_image, input_shape);
  xt::xarray<float> input_hwc_f32 = xt::cast<float>(input_hwc_u8) / 255.0f;
  xt::xarray<float> input_chw =
      xt::transpose(input_hwc_f32, {0, 3, 1, 2});  // (1, 3, H, W)

  std::vector<int> output_shape = {1, 3, output_h, output_w};
  xt::xarray<float> accumulated_output = xt::zeros<float>(output_shape);
  xt::xarray<float> weight_map = xt::zeros<float>({output_h, output_w});

  // Upscaler tiles fade on all four edges (image borders are handled by the
  // weight normalization), unlike the VAE blend which keeps borders solid.
  int output_overlap = min_overlap * kScaleFactor;
  int fade_size = output_overlap / 2;
  xt::xarray<float> tile_weight =
      xt::ones<float>({output_tile_size, output_tile_size});

  if (fade_size > 0) {
    for (int i = 0; i < fade_size; ++i) {
      float alpha = static_cast<float>(i + 1) / fade_size;
      xt::view(tile_weight, i, xt::all()) *= alpha;
      xt::view(tile_weight, output_tile_size - 1 - i, xt::all()) *= alpha;
      xt::view(tile_weight, xt::all(), i) *= alpha;
      xt::view(tile_weight, xt::all(), output_tile_size - 1 - i) *= alpha;
    }
  }

  int tile_count = 0;
  for (int y : y_coords) {
    for (int x : x_coords) {
      xt::xarray<float> input_tile =
          xt::view(input_chw, 0, xt::all(), xt::range(y, y + tile_size),
                   xt::range(x, x + tile_size));

      std::vector<float> tile_input_vec(input_tile.begin(), input_tile.end());
      std::vector<float> tile_output_vec(
          (size_t)1 * 3 * output_tile_size * output_tile_size);

      run_tile(tile_input_vec, tile_output_vec);

      std::vector<int> tile_output_shape = {
          1, 3, output_tile_size, output_tile_size};
      xt::xarray<float> output_tile =
          xt::adapt(tile_output_vec, tile_output_shape);

      int out_x = x * kScaleFactor;
      int out_y = y * kScaleFactor;

      for (int c = 0; c < 3; ++c) {
        auto acc_slice = xt::view(accumulated_output, 0, c,
                                  xt::range(out_y, out_y + output_tile_size),
                                  xt::range(out_x, out_x + output_tile_size));
        auto tile_slice = xt::view(output_tile, 0, c, xt::all(), xt::all());
        acc_slice += tile_slice * tile_weight;
      }

      auto weight_slice =
          xt::view(weight_map, xt::range(out_y, out_y + output_tile_size),
                   xt::range(out_x, out_x + output_tile_size));
      weight_slice += tile_weight;

      tile_count++;
      const int total_tiles = num_tiles_w * num_tiles_h;
      if (on_tile_progress) on_tile_progress(tile_count, total_tiles);
      std::cout << "Processed tile " << tile_count << "/"
                << total_tiles << std::endl;
    }
  }

  // Normalize directly into the final interleaved RGB8 buffer. Avoid materializing
  // separate normalized-float, transposed, clamped and scaled full-frame copies;
  // for 4160x4160 these intermediates can otherwise add hundreds of MiB.
  const size_t output_pixels = static_cast<size_t>(output_w) * output_h;
  xt::xarray<uint8_t> output_uint8 =
      xt::empty<uint8_t>({1, output_h, output_w, 3});
  const float *accumulated = accumulated_output.data();
  const float *weights = weight_map.data();
  uint8_t *rgb = output_uint8.data();

  for (size_t pixel = 0; pixel < output_pixels; ++pixel) {
    const float inv_weight = 1.0f / std::max(weights[pixel], 1e-8f);
    for (int channel = 0; channel < 3; ++channel) {
      const float value =
          std::clamp(accumulated[static_cast<size_t>(channel) * output_pixels +
                                 pixel] * inv_weight,
                     0.0f, 1.0f);
      rgb[pixel * 3 + channel] =
          static_cast<uint8_t>(value * 255.0f);
    }
  }

  return output_uint8;
}

inline xt::xarray<uint8_t> upscaleWithQnn(
    const std::vector<uint8_t> &input_image, int width, int height,
    std::unique_ptr<QnnModel> &upscaler_model,
    const std::function<void(int, int)> &on_tile_progress = {}) {
  if (!upscaler_model) {
    throw std::runtime_error("Upscaler model not provided");
  }

  QnnModel::UpscalerTensorShape shape;
  if (!upscaler_model->getUpscalerTensorShape(shape) ||
      shape.inputWidth != shape.inputHeight ||
      shape.outputWidth != shape.outputHeight) {
    throw std::runtime_error(
        "QNN upscaler graph must expose square RGB input/output tiles.");
  }
  const int overlap = shape.inputWidth == kTileSize
                          ? kMinOverlap
                          : std::max(8, shape.inputWidth / 16);
  QNN_INFO("Upscaling %dx%d to %dx%d using QNN, tile=%dx%d, overlap=%d",
           width, height, width * kScaleFactor, height * kScaleFactor,
           shape.inputWidth, shape.inputHeight, overlap);

  return upscaleTiled(
      input_image, width, height,
      [&](const std::vector<float> &in, std::vector<float> &out) {
        if (StatusCode::SUCCESS !=
            upscaler_model->executeUpscalerGraphs(
                const_cast<float *>(in.data()), out.data())) {
          throw std::runtime_error("Upscaler execution failed for tile");
        }
      },
      shape.inputWidth, overlap, on_tile_progress);
}

inline xt::xarray<uint8_t> upscaleWithMnn(
    const std::vector<uint8_t> &input_image, int width, int height,
    const std::string &model_path, bool use_opencl,
    const std::function<void(int, int)> &on_tile_progress = {}) {
  auto interpreter = std::shared_ptr<MNN::Interpreter>(
      createMnnInterpreterMmap(model_path.c_str()));
  if (!interpreter) {
    throw std::runtime_error("Failed to create MNN interpreter from: " +
                             model_path);
  }

  MnnSessionOptions opts;
  opts.use_opencl = use_opencl;
  if (use_opencl) {
    auto cache_dir = ensureCacheDir(
        std::filesystem::path(model_path).parent_path().string());
    opts.cache_file =
        (cache_dir.empty()
             ? model_path
             : cache_dir + "/" +
                   std::filesystem::path(model_path).filename().string()) +
        ".mnnc";
  }

  auto session = createMnnSession(interpreter.get(), opts);
  if (!session) {
    throw std::runtime_error("Failed to create MNN session");
  }

  QNN_INFO("Upscaling %dx%d to %dx%d using MNN (%s)", width, height,
           width * kScaleFactor, height * kScaleFactor,
           use_opencl ? "OpenCL" : "CPU");

  auto input_tensor = interpreter->getSessionInput(session, nullptr);
  auto output_tensor = interpreter->getSessionOutput(session, nullptr);

  return upscaleTiled(
      input_image, width, height,
      [&](const std::vector<float> &in, std::vector<float> &out) {
        std::vector<int> dims = {1, 3, kTileSize, kTileSize};
        interpreter->resizeTensor(input_tensor, dims);
        interpreter->resizeSession(session);

        auto host_tensor = MNN::Tensor::create<float>(
            dims, const_cast<float *>(in.data()), MNN::Tensor::CAFFE);
        input_tensor->copyFromHostTensor(host_tensor);
        delete host_tensor;

        if (interpreter->runSession(session) != 0) {
          throw std::runtime_error("MNN inference failed for tile");
        }

        auto output_host =
            MNN::Tensor::create<float>({1, 3, kOutputTileSize, kOutputTileSize},
                                       nullptr, MNN::Tensor::CAFFE);
        output_tensor->copyToHostTensor(output_host);
        memcpy(out.data(), output_host->host<float>(),
               out.size() * sizeof(float));
        delete output_host;
      },
      kTileSize, kMinOverlap, on_tile_progress);
}

}  // namespace upscaler

#endif  // UPSCALER_HPP
