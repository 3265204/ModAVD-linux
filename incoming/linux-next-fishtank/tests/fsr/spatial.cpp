// SPDX-License-Identifier: MIT
#include "host-frame-generation.h"
#include <QCoreApplication>
#include <QTimer>
#include <cstdio>
using android::skin::HostFrameGeneration;

int main(int argc, char** argv) {
    QCoreApplication app(argc, argv);
    const bool fg = qgetenv("MODAVD_HOST_FRAME_GENERATION") == "1";
    const int target = qgetenv("MODAVD_HOST_SUPER_RESOLUTION").chopped(1).toInt();
    if (!HostFrameGeneration::requested() || !target) return 2;
    const QSize size(640, 360), output(target * 16 / 9, target);
    int originals = 0, generated = 0, scaled = 0, submitted = 0;
    bool invalid = false;
    HostFrameGeneration ctrl(
        [&](const QImage& frame, bool mid) {
            ++(mid ? generated : originals);
            if (frame.size() == output) {
                ++scaled;
                auto pixel = frame.pixelColor(8, 8);
                if (qAbs(pixel.red() - 60) > 5 || qAbs(pixel.green() - 120) > 5 ||
                    qAbs(pixel.blue() - 180) > 5 || pixel.alpha() != 255)
                    invalid = true;
            } else if (frame.size() != size)
                invalid = true;
            ctrl.notePaint(frame, false);
        },
        [] { return true; }, [] { return 6944444LL; });
    QTimer timer;
    timer.setTimerType(Qt::PreciseTimer);
    QObject::connect(&timer, &QTimer::timeout, [&] {
        QImage frame(size, QImage::Format_RGB888);
        frame.fill(QColor(60, 120, 180));
        for (int x = 0; x < 640; ++x)
            for (int y = 50; y < 310; y += 2) {
                int v = (x + submitted * 8 + y) % 64;
                frame.setPixelColor(x, y, QColor(32 + v, 128 - v, 200 + v / 2));
            }
        ctrl.enqueueBorrowedFrame(frame);
        if (++submitted == 60) {
            timer.stop();
            QTimer::singleShot(300, &app, &QCoreApplication::quit);
        }
    });
    timer.start(32);
    app.exec();
    std::printf("target=%d fg=%d originals=%d generated=%d scaled=%d invalid=%d\n", target, fg,
                originals, generated, scaled, invalid);
    return invalid || scaled < 30 || !originals || (fg ? !generated : generated != 0);
}
