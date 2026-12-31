#include "SdxlCpuPlan.h"
#include <cassert>

int main() {
  constexpr uint64_t checkpoint = 6940000000ULL;
  const auto fast = sdxl_cpu_plan(8, checkpoint, checkpoint);
  assert(fast.threads == 8 && fast.map_weights);
  const auto stream = sdxl_cpu_plan(6, checkpoint - 1, checkpoint);
  assert(stream.threads == 6 && !stream.map_weights);
  assert(!sdxl_cpu_plan(8, checkpoint, 0).map_weights);
  assert(sdxl_cpu_plan(16, checkpoint, checkpoint).threads == 8);
  assert(sdxl_cpu_plan(0, 0, checkpoint).threads == 4);
  assert(sdxl_cpu_plan(8, 0, checkpoint).threads == 4);
  assert(sdxl_cpu_plan(2, 0, checkpoint).threads == 2);
  assert(!sdxl_cpu_plan(8, 0, checkpoint).map_weights);
}
