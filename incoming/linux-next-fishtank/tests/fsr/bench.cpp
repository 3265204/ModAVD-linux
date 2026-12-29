// SPDX-License-Identifier: MIT
#include "host-frame-generation.h"
#include "fsr_provider_qa.cpp"
#include <QCoreApplication>
#include <string_view>
#include <QPainter>
#include <chrono>
#include <cstring>
#include <thread>

using android::skin::HostFrameGeneration;
using Clock = std::chrono::steady_clock;
using namespace std::chrono_literals;

// A cyclic horizontal pan with 8 px of motion per original. Views of a doubled
// strip test padded stride and keep memory bounded at higher resolutions.
static QImage strip(int w, int h) {
    auto base = image(w, h, 0);
    QImage result(2 * w, h + 1, QImage::Format_RGBA8888);
    for (int y = 0; y < h; ++y) {
        const auto* row = base.data() + size_t(w) * y * 4;
        std::memcpy(result.scanLine(y), row, 4 * w);
        std::memcpy(result.scanLine(y) + 4 * w, row, 4 * w);
    }
    return result;
}

int main(int argc, char** argv) {
    QCoreApplication app(argc, argv);
    const bool repeat = argc == 5 && std::string_view(argv[4]) == "--repeat";
    if (argc != 4 && !repeat) {
        std::fprintf(stderr, "usage: bench <height> <input Hz> <display Hz> [--repeat]\n");
        return 2;
    }
    const int h = std::atoi(argv[1]), hz = std::atoi(argv[2]), display = std::atoi(argv[3]);
    if ((h != 360 && h != 720 && h != 1080) ||
        (hz != 24 && hz != 30 && hz != 48 && hz != 60 && hz != 72 && hz != 70 && hz != 80 && hz != 90 && hz != 120) ||
        (display != 60 && display != 120 && display != 144) || (repeat && hz % 3)) return 2;
    const int w = h * 16 / 9;
    const auto packed = strip(w, h).convertToFormat(QImage::Format_RGB888);
    std::vector<QImage> sequence;
    for (int shift = 0; shift < w; shift += 8)
        sequence.emplace_back(packed.constBits() + (w - shift) * 3, w, h,
                              packed.bytesPerLine(), packed.format());
    QImage canvas(w, h, QImage::Format_RGB32);
    int originals = 0, generated = 0, seen = 0;
    bool invalid = false;
    const bool adaptive = qgetenv("MODAVD_HOST_FRAME_GENERATION_NVOF") == "1" ||
                          qEnvironmentVariableIntValue("MODAVD_HOST_FRAME_GENERATION_MULTIPLIER") > 2;
    const int limit = adaptive ? qEnvironmentVariableIntValue("MODAVD_HOST_FRAME_GENERATION_MULTIPLIER") : 2;
    int burst = 0, peak = 0;
    QImage lastGenerated;
    std::vector<double> intervals;
    Clock::time_point lastPaint;
    const bool guest165 = qEnvironmentVariableIntValue("TEST_GUEST_165HZ") == 1;
    const bool variable = qEnvironmentVariableIntValue("TEST_VARIABLE_165HZ") == 1;
    const bool scenes = qEnvironmentVariableIntValue("TEST_SCENES_165HZ") == 1;
    if (scenes && variable) return 2;
    if ((variable || scenes) && (repeat || limit < 3 || hz != 120 || display != 144)) return 2;
    std::vector<Clock::duration> arrivals;
    std::vector<double> originalDelay;
    Clock::time_point start;
    constexpr int seconds = 3;
    HostFrameGeneration controller([&](const QImage& frame, bool middle) {
        const auto elapsed = Clock::now() - start;
        if (frame.isNull() || (!middle && frame.size()!=canvas.size()) ||
            (middle && (frame.width()*h!=frame.height()*w || !seen))) invalid = true;
        if (!middle) {
            if (scenes && size_t(seen) < arrivals.size() && elapsed >= 1s) {
                // Includes producer wakeup jitter and presentation queue time.
                // This is not a measurement of device input or display scanout.
                originalDelay.push_back(std::chrono::duration<double, std::milli>(
                        elapsed - arrivals[seen]).count());
            }
            const auto& expected = sequence[seen % sequence.size()];
            if (repeat ? frame != expected : frame.cacheKey() != expected.cacheKey()) invalid = true;
            ++seen;
        }
        if (middle) {
            if (++burst >= limit || frame == lastGenerated) invalid = true;
            peak = std::max(peak, burst);
            lastGenerated = frame;
        } else {
            burst = 0;
            lastGenerated = {};
        }
        QPainter painter(&canvas);
        painter.setCompositionMode(QPainter::CompositionMode_Source);
        painter.setRenderHint(QPainter::SmoothPixmapTransform); painter.drawImage(canvas.rect(), frame);
        painter.end();
        controller.notePaint(canvas, false);
        if (elapsed >= 1s && elapsed < 1s + seconds * 1s) {
            ++(middle ? generated : originals);
            const auto stamp = Clock::now();
            if (lastPaint.time_since_epoch().count())
                intervals.push_back(std::chrono::duration<double, std::milli>(stamp - lastPaint).count());
            lastPaint = stamp;
        }
    }, [] { return true; }, [=] { return 1000000000LL / display; });
    start = Clock::now() + 100ms;
    // Warm up at 120 FPS, then cross half refresh and recover. Quantize
    // the full timeline once so half-second transitions do not reset phase.
    const int rates[] = {120, 120, 90, 80, 60, 90, 120, 120};
    const int sceneRates[] = {120, 120, 55, 55, 120, 120, 55, 55};
    for (int segment = 0; segment < (seconds + 1) * 2; ++segment) {
        const int rate = scenes ? sceneRates[segment] : variable ? rates[segment] : hz;
        // Ceil both endpoints: an odd rate needs alternating 28/27-frame halves.
        const int first = (segment * rate + 1) / 2;
        const int end = ((segment + 1) * rate + 1) / 2;
        for (int index = first; index < end; ++index) {
            // A missing burst during the recovery leaves a 7-tick gap.
            if (scenes && index >= 300 && index < 304) continue;
            auto ns = index * 1000000000LL / rate;
            if (guest165 || variable || scenes) {
                auto tick = (index * 165LL + rate / 2) / rate;
                // Late frames at 55 FPS arrive after 4 or 5 guest refreshes,
                // followed by a short interval. Keep every original in order.
                if (scenes && rate == 55) {
                    const int phase = index % 55;
                    tick += phase == 24 ? 2 : int(phase % 4 == 1);
                }
                ns = tick * 1000000000LL / 165;
            }
            arrivals.push_back(std::chrono::nanoseconds(ns));
        }
    }
    const int count = int(arrivals.size());
    std::thread producer([&] {
        for (int i = 0; i < count; ++i) {
            std::this_thread::sleep_until(start + arrivals[i]);
            if (repeat)
                controller.enqueueBorrowedFrame(sequence[(i / 3) % sequence.size()]);
            else
                controller.enqueueOwnedFrame(sequence[i % sequence.size()]);
        }
        std::this_thread::sleep_until(start + (seconds + 1) * 1s + 150ms);
        QMetaObject::invokeMethod(&app, &QCoreApplication::quit, Qt::QueuedConnection);
    });
    app.exec();
    producer.join();
    if (variable) std::printf("Variable 165 Hz guest, 120/90/80/60/90/120 FPS\n");
    if (scenes) std::printf("Scene changes, 165 Hz guest, 120/55/120/55 FPS\n");
    if ((variable || scenes) && (peak < 2 || intervals.empty())) return 4;
    const int expected = repeat ? count / 3 : count;
    std::printf("Qt offscreen %dx%d %d->%d Hz, originals=%d/%d ordered=%d, "
                "%ds window: real=%.2f generated=%.2f total=%.2f /s\n",
                w, h, hz, display, seen, expected, !invalid, seconds,
                double(originals)/seconds, double(generated)/seconds, double(originals+generated)/seconds);
    if (!intervals.empty()) {
        std::sort(intervals.begin(), intervals.end());
        const auto pct = [&](int n) { return intervals[intervals.size() * n / 100]; };
        std::printf("Paint interval ms p5/median/p95/p99/max %.2f %.2f %.2f %.2f %.2f\n",
                    pct(5), pct(50), pct(95), pct(99), intervals.back());
        if (scenes) {
            const auto gaps = std::count_if(intervals.begin(), intervals.end(),
                                            [](double ms) { return ms > 12.0; });
            std::printf("Paint gaps over 12 ms: %d/%d\n", int(gaps), int(intervals.size()));
            if (size_t(gaps) * 25 > intervals.size() || originalDelay.empty()) return 4;
            std::sort(originalDelay.begin(), originalDelay.end());
            const auto median = originalDelay[originalDelay.size() / 2];
            const auto tail = originalDelay[originalDelay.size() * 95 / 100];
            std::printf("Original queue time ms median/p95 %.2f %.2f\n", median, tail);
            if (median > 20.0 || tail > 29.0) return 4;
        }
        if (adaptive && hz == 120 && display == 144 && !repeat &&
            (pct(95) > 10.5 || pct(5) < 3.5 || (originals + generated) < seconds * 137)) return 4;
    }
    if (adaptive) {
        const int distinctHz = repeat ? hz / 3 : hz;
        const int target = std::min(display, distinctHz * limit);
        std::printf("Adaptive cap=%d peak=%d target=%d\n",limit,peak+1,target);
        if ((originals + generated) > seconds * (target+2)) return 1;
        if (display >= 2*distinctHz && (originals + generated)*10 < 8*seconds*target) return 1;
    }
    if (invalid || seen != expected || (display == hz && generated != 0)) return 1;
    if (display > hz && !generated) return 3;
    return 0;
}
