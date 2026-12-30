#ifndef UPSCALER_HPP
#define UPSCALER_HPP

#include <MNN/Interpreter.hpp>
#include <algorithm>
#include <functional>
#include <chrono>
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

  if (width < tile_size || height < tile_size ||
      input_image.size() != static_cast<size_t>(width) * height * 3)
    throw std::invalid_argument("Invalid upscaler input dimensions.");

  using Clock = std::chrono::steady_clock;
  const auto start = Clock::now();
  Clock::duration inference{};
  const size_t plane = tile_size * tile_size;
  const size_t out_plane = output_tile_size * output_tile_size;
  std::vector<float> input(3 * plane), output(3 * out_plane);
  // After each horizontal pass only the overlap can be touched again.
  // Retain one tile-height of rows, indexed by absolute y modulo its height.
  const size_t stripe = static_cast<size_t>(output_w) * output_tile_size;
  std::vector<float> sums(3 * stripe), weights(stripe);
  xt::xarray<uint8_t> result = xt::empty<uint8_t>({1, output_h, output_w, 3});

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
  for (int yi = 0; yi < num_tiles_h; ++yi) {
    const int y = y_coords[yi];
    const int top = y * kScaleFactor;
    for (int x : x_coords) {
      for (int r = 0; r < tile_size; ++r) {
        const auto *src = input_image.data() + (size_t(y + r) * width + x) * 3;
        for (int c = 0; c < tile_size; ++c) {
          for (int k = 0; k < 3; ++k)
            input[k * plane + r * tile_size + c] = src[c * 3 + k] / 255.0f;
        }
      }
      const auto before = Clock::now();
      run_tile(input, output);
      inference += Clock::now() - before;

      for (int r = 0; r < output_tile_size; ++r) {
        const size_t dst = size_t((top + r) % output_tile_size) * output_w +
                           x * kScaleFactor;
        const size_t src = r * output_tile_size;
        const float *mask = tile_weight.data() + src;
        for (int k = 0; k < 3; ++k) {
          float *sum = sums.data() + k * stripe + dst;
          const float *values = output.data() + k * out_plane + src;
          for (int c = 0; c < output_tile_size; ++c)
            sum[c] += values[c] * mask[c];
        }
        for (int c = 0; c < output_tile_size; ++c)
          weights[dst + c] += mask[c];
      }
      ++tile_count;
      if (on_tile_progress) on_tile_progress(tile_count, num_tiles_w * num_tiles_h);
    }

    const int end = yi + 1 < num_tiles_h ? y_coords[yi + 1] * kScaleFactor : output_h;
    for (int row = top; row < end; ++row) {
      const size_t base = size_t(row % output_tile_size) * output_w;
      auto *rgb = result.data() + size_t(row) * output_w * 3;
      for (int x = 0; x < output_w; ++x) {
        const float inv = 1.0f / std::max(weights[base + x], 1e-8f);
        weights[base + x] = 0;
        for (int k = 0; k < 3; ++k) {
          float &sum = sums[k * stripe + base + x];
          rgb[x * 3 + k] = static_cast<uint8_t>(std::clamp(sum * inv, 0.0f, 1.0f) * 255.0f);
          sum = 0;
        }
      }
    }
  }
  using Ms = std::chrono::duration<double, std::milli>;
  QNN_INFO("Upscale %d tiles: inference %.1f ms, tiling and blending %.1f ms",
           tile_count, Ms(inference).count(), Ms(Clock::now() - start - inference).count());
  return result;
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
