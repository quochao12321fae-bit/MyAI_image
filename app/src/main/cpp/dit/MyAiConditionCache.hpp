#pragma once
#include <cstring>
#include <list>
#include <new>
#include <tuple>

// Owned by one LLMEmbedder. The pipeline serializes requests. Only cache the
// encoder result, before per-request concatenation, sampling and VAE work.
class MyAiConditionCache {
    using Images = std::vector<sd::Tensor<float>>;
    static constexpr size_t budget = 48u * 1024u * 1024u;
    bool adapted = false;

    static auto options(const ConditionerParams& p, int threads) {
        const auto& r = p.ref_image_params;
        return std::make_tuple(threads, p.clip_skip, p.width, p.height, p.zero_out_masked,
                               p.ref_images != nullptr, r.pass_to_vlm, r.pass_to_dit,
                               r.ref_index_mode, r.force_ref_timestep_zero, r.resize_before_vae,
                               r.vae_input_max_pixels, r.vlm_resize_mode, r.vlm_min_size,
                               r.vlm_max_size, r.resize_vae_to_target);
    }

    struct Entry {
        ConditionerParams key;
        int threads;
        Images images;
        SDCondition result;
        size_t bytes;
    };
    std::list<Entry> entries;

    static bool sameImages(const Images& a, const Images& b) {
        if (a.size() != b.size()) return false;
        for (size_t i = 0; i < a.size(); ++i) {
            if (a[i].shape() != b[i].shape() || a[i].numel() != b[i].numel()) return false;
            if (!a[i].empty() && std::memcmp(a[i].data(), b[i].data(), a[i].numel() * sizeof(float))) return false;
        }
        return true;
    }

public:
    void clear() { entries.clear(); }

    void setAdapter(bool active) {
        if (active || adapted) clear();
        adapted = active;
    }

    template<class Encode>
    SDCondition run(int threads, const ConditionerParams& p, Encode encode) {
        if (adapted || p.minimax_h3_references) return encode();
        for (auto it = entries.begin(); it != entries.end(); ++it) {
            if (it->key.text != p.text || options(it->key, it->threads) != options(p, threads)) continue;
            if (p.ref_images && !sameImages(it->images, *p.ref_images)) continue;
            entries.splice(entries.begin(), entries, it);
            LOG_INFO("[MyAI] encoder cache hit");
            return entries.front().result; // owning tensor copies, never shared mutable buffers
        }

        auto result = encode();
        if (result.c_crossattn.empty()) return result;
        // These are the only fields populated by the pinned LLMEmbedder.
        size_t bytes = p.text.size() + result.c_crossattn.numel() * sizeof(float)
                       + result.c_token_types.numel() * sizeof(int32_t);
        for (const auto& t : result.extra_c_crossattns) bytes += t.numel() * sizeof(float);
        if (p.ref_images) {
            for (const auto& t : *p.ref_images) bytes += t.numel() * sizeof(float);
        }
        if (bytes > budget) return result;
        // At most a positive and negative embedding. Both share one RAM limit.
        while (!entries.empty() && (entries.size() >= 2 || entries.front().bytes + bytes > budget))
            entries.pop_back();
        try {
            Entry entry{p, threads, {}, result, bytes};
            if (p.ref_images) entry.images = *p.ref_images;
            entries.push_front(std::move(entry));
            auto& saved = entries.front();
            saved.key.ref_images = p.ref_images ? &saved.images : nullptr;
        } catch (const std::bad_alloc&) {
            clear();
        }
        return result;
    }
};
