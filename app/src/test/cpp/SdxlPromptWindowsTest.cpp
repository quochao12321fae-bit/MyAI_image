#include "../../main/cpp/src/SdxlPromptWindows.hpp"
#include <cassert>
#include <cmath>

int main() {
  using namespace sdxl_prompt;
  assert(graphTokens(77, 1) == 77);
  assert(graphTokens(154, 1) == 77);
  assert(graphTokens(154, 2) == 154);
  assert(graphTokens(231, 2) == 77);
  assert(graphTokens(231, 0) == 231);
  std::vector<float> scratch;
  float out[2];
  for (int count : {0, 1, 75, 76, 150, 151, 225, 226, 299, 300}) {
    const int chunks = std::max(1, (count + 74) / 75);
    int calls = 0;
    predict(count, chunks, 2, out, scratch, [&](int index, float *dst) {
      assert(index == calls);
      ++calls;
      dst[0] = float(index);
      dst[1] = -1;
    });
    const int tail = std::clamp(count - 150, 0, 75);
    const float expected = (std::clamp(count - 75, 0, 75) + 2.f * tail + 3.f * std::max(0, count - 225)) / std::max(1, count);
    assert(calls == chunks && std::abs(out[0] - expected) < 1e-6 && out[1] == -1);
  }
  assert(graphTokens(308, 3) == 77);
  try {
    predict(301, 4, 2, out, scratch, [](int, float *) { assert(false); });
    assert(false);
  } catch (const std::invalid_argument &) {}
  try {
    predict(226, 3, 2, out, scratch, [](int, float *) { assert(false); });
    assert(false);
  } catch (const std::invalid_argument &) {}
}
