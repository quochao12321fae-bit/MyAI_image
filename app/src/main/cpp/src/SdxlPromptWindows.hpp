#pragma once

#include <algorithm>
#include <stdexcept>
#include <vector>

// A 77-position QNN graph cannot consume concatenated CLIP outputs. Evaluate
// each window on the same latent and timestep before the caller applies CFG.
// A short tail should not outweigh either of the preceding full windows.
namespace sdxl_prompt {
inline int graphTokens(int context, int graph_chunks) {
  return graph_chunks > 0 && context > 77 * graph_chunks ? 77 : context;
}

template <class Evaluate>
void predict(int content, int chunks, int elements, float *out,
             std::vector<float> &scratch, Evaluate evaluate) {
  if (chunks < 1 || chunks > 3 || content < 0 || content > chunks * 75)
    throw std::invalid_argument("Invalid SDXL prompt window count");
  evaluate(0, out);
  if (chunks == 1) return;
  scratch.resize(elements);
  int total = 75;
  for (int i = 1; i < chunks; ++i) {
    evaluate(i, scratch.data());
    const int weight = std::clamp(content - i * 75, 1, 75);
    total += weight;
    const float ratio = static_cast<float>(weight) / total;
    for (int j = 0; j < elements; ++j)
      out[j] += (scratch[j] - out[j]) * ratio;
  }
}
}  // namespace sdxl_prompt
