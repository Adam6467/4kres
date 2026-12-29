#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

namespace forge {

// Computes a smooth raised-cosine feather weight in [0.0f, 1.0f]
// for pixels inside the tile overlap apron to eliminate visible tile seams.
inline float ComputeFeatherWeight(
    int x,
    int y,
    int tileW,
    int tileH,
    int overlapLeft,
    int overlapTop,
    int overlapRight,
    int overlapBottom
) {
    auto ramp = [](int dist, int span) -> float {
        if (span <= 0) return 1.0f;
        float t = std::clamp(static_cast<float>(dist + 1) / static_cast<float>(span + 1), 0.0f, 1.0f);
        return 0.5f - 0.5f * std::cos(t * 3.14159265358979323846f);
    };

    float wx = 1.0f;
    if (overlapLeft > 0 && x < overlapLeft) {
        wx = std::min(wx, ramp(x, overlapLeft));
    }
    if (overlapRight > 0 && x >= tileW - overlapRight) {
        wx = std::min(wx, ramp((tileW - 1) - x, overlapRight));
    }

    float wy = 1.0f;
    if (overlapTop > 0 && y < overlapTop) {
        wy = std::min(wy, ramp(y, overlapTop));
    }
    if (overlapBottom > 0 && y >= tileH - overlapBottom) {
        wy = std::min(wy, ramp((tileH - 1) - y, overlapBottom));
    }

    return wx * wy;
}

// Accumulates an RGBA8888 upscaled tile into float RGB + weight accumulation buffers.
inline void AccumulateFeatheredTile(
    const uint8_t* tileRgba,
    int tileW,
    int tileH,
    int dstX,
    int dstY,
    int dstW,
    int dstH,
    int overlapLeft,
    int overlapTop,
    int overlapRight,
    int overlapBottom,
    std::vector<float>& accumRgb,
    std::vector<float>& accumWeight
) {
    for (int ty = 0; ty < tileH; ++ty) {
        const int oy = dstY + ty;
        if (oy < 0 || oy >= dstH) continue;
        for (int tx = 0; tx < tileW; ++tx) {
            const int ox = dstX + tx;
            if (ox < 0 || ox >= dstW) continue;

            const float w = ComputeFeatherWeight(
                tx, ty, tileW, tileH,
                overlapLeft, overlapTop, overlapRight, overlapBottom
            );

            const size_t srcIdx = (static_cast<size_t>(ty) * tileW + tx) * 4;
            const size_t dstPx = static_cast<size_t>(oy) * dstW + ox;
            const size_t dstRgbIdx = dstPx * 3;

            accumRgb[dstRgbIdx + 0] += static_cast<float>(tileRgba[srcIdx + 0]) * w;
            accumRgb[dstRgbIdx + 1] += static_cast<float>(tileRgba[srcIdx + 1]) * w;
            accumRgb[dstRgbIdx + 2] += static_cast<float>(tileRgba[srcIdx + 2]) * w;
            accumWeight[dstPx] += w;
        }
    }
}

}  // namespace forge
