// SPDX-License-Identifier: MIT
#include "host-frame-refresh.h"
#include <cassert>
#include <limits>

int main() {
    using android::skin::hostRefreshInterval;
    assert(hostRefreshInterval(143.913, 165) == int64_t(1e9 / 143.913));
    assert(hostRefreshInterval(144, 120) == 1000000000LL / 120);
    assert(hostRefreshInterval(165, 165) == 1000000000LL / 165);
    assert(hostRefreshInterval(60, 165) == 1000000000LL / 60);
    assert(hostRefreshInterval(144, 0) == 1000000000LL / 144);
    assert(hostRefreshInterval(std::numeric_limits<double>::quiet_NaN(), 120) == 1000000000LL / 120);
    assert(hostRefreshInterval(0, 0) == 0);
}
