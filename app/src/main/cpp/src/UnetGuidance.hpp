#pragma once

#include <algorithm>
#include <stdexcept>
#include <vector>
#include <xtensor/xarray.hpp>

// UNet writes [negative, positive]. Keep the singleton batch dimension on
// the scheduler input and never materialize a second batch or two slices.
inline void combineUnetBatch(const std::vector<float>& batch, float cfg,
                             bool skip_uncond, xt::xarray<float>& prediction) {
  const size_t n = prediction.size();
  if (!n || prediction.dimension() != 4 || prediction.shape()[0] != 1 ||
      batch.size() % 2 || batch.size() / 2 != n)
    throw std::invalid_argument("UNet CFG tensor size mismatch");

  const float* neg = batch.data();
  const float* pos = neg + n;
  float* dst = prediction.data();
  if (skip_uncond) {
    std::copy_n(pos, n, dst);
    return;
  }
  for (size_t i = 0; i < n; ++i)
    dst[i] = neg[i] + cfg * (pos[i] - neg[i]);
}
