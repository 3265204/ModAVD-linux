# Offline Unity refresh policy sample

[简体中文](README.md)

This archive contains the license notices, interface declarations, pure C++ policy and synthetic tests from the earlier experiment. It covers input validation only. It excludes runtime loaders, compatibility records, applications and game files. The interface has no executable implementation here. Keep this directory out of releases.

The policy considers only explicitly approved default, 30 or 60 FPS requests and a target above 60 and at most 500. Other valid requests retain their original value. Invalid input must be rejected. The result says nothing about the achievable display or application frame rate. Run the tests in this directory without a device.

```sh
c++ -std=c++17 -Wall -Wextra -Werror -I include tests/policy_test.cpp -o "$OUT/policy_test"
"$OUT/policy_test"
```

Set `OUT` to a separate empty directory. Discard that directory after testing.
