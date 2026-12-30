// Run with the core's xtensor and xtl include paths, using C++17.
#include "../../main/cpp/src/UnetGuidance.hpp"
#include <cassert>
#include <limits>

int main() {
  for (size_t side : {64, 128}) {
    const size_t n = 4 * side * side;
    std::vector<float> batch(2 * n);
    auto out = xt::xarray<float>::from_shape({1u, 4u, side, side});
    float *buffer = out.data();
    for (size_t i = 0; i < n; ++i) {
      batch[i] = float(i % 32) / 16;
      batch[i + n] = float(i % 15) / 8;
    }
    for (float cfg : {0.f, 1.f, 7.f}) {
      combineUnetBatch(batch, cfg, false, out);
      assert(out.data() == buffer);
      for (size_t i = 0; i < n; ++i)
        assert(buffer[i] == batch[i] + cfg * (batch[n+i] - batch[i]));
    }
    std::fill_n(batch.begin(), n, std::numeric_limits<float>::quiet_NaN());
    combineUnetBatch(batch, 1.f, true, out);
    assert(std::equal(batch.begin() + n, batch.end(), out.begin()));
    batch.pop_back();
    try {
      combineUnetBatch(batch, 7.f, false, out);
      return 1;
    } catch (const std::invalid_argument&) {}
  }
}
