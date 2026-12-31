#pragma once

#include <algorithm>
#include <cstdint>

struct SdxlCpuPlan {
  int threads;
  bool map_weights;
};

// Budget excludes Android's low-memory reserve. Allow for the full file
// even though clean mmap pages are reclaimable and loaded on demand.
inline SdxlCpuPlan sdxl_cpu_plan(int allowed, uint64_t budget, uint64_t file_size) {
  const int limit = budget == 0 ? 4 : 8;
  return {allowed > 0 ? std::min(allowed, limit) : 4,
          sizeof(void*) >= 8 && file_size > 0 && file_size <= budget};
}
