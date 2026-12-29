// SPDX-License-Identifier: MIT
#include "fsr_provider_qa.cpp"

static bool checkMultiPhase() {
    FsrDisplayPlaneProvider p;
    if (!p.initialize(L"")) return false;
    constexpr int w = 640, h = 360;
    constexpr size_t bytes = w * h * 4;
    Image out;
    int offset = 0;
    // Allow the SDK motion history to warm up before comparing to a blend.
    int warmed = 0;
    for (int factor : {6, 6, 6, 6, 6, 6, 6, 6, 3, 4, 5, 6}) {
        const int step = 2 * factor;
        auto left = image(w, h, offset);
        auto right = image(w, h, offset + step);
        if (!p.generate(left.data(), right.data(), w, h, w * 4, w * 4, !offset, 33.33f, out, factor) ||
            out.size() != bytes * (factor - 1)) return false;
        double motionError = 0, blendError = 0;
        for (int i = 1; i < factor; ++i) {
            const auto truth = image(w, h, offset + i * 2);
            Image frame(out.begin() + (i - 1) * bytes, out.begin() + i * bytes);
            Image blend(bytes);
            for (size_t k = 0; k < bytes; k++) {
                blend[k] = (left[k] * (factor - i) + right[k] * i + factor / 2) / factor;
            }
            const auto error = mae(frame, truth, w, h);
            if (error >= std::min(mae(left, truth, w, h), mae(right, truth, w, h))) return false;
            motionError += error;
            blendError += mae(blend, truth, w, h);
        }
        std::printf("FSR %dx motion MAE %.3f, blend %.3f\n", factor, motionError / (factor - 1), blendError / (factor - 1));
        if (offset >= 60 && factor == 6 && motionError < blendError * 0.5) ++warmed;
        offset += step;
    }
    if (warmed < 2) return false;
    Image black(bytes, 0), white(bytes, 255);
    for (int factor : {1, 3, 6, 7}) {
        if (p.generate(black.data(), white.data(), w, h, w * 4, w * 4, false, 30.f, out, factor) ||
            !out.empty()) return false;
    }
    return !p.generate(black.data(), black.data(), w, h, w * 4, w * 4, false, 30.f, out, 6) && out.empty();
}
int main() {
    wchar_t name[] = L"linux";
    wchar_t* args[] = {name, name, nullptr};
    if (!checkMultiPhase()) return 4;
    return wmain(2, args);
}
