// SPDX-License-Identifier: MIT
#include "fsr_provider_qa.cpp"

int main() {
    wchar_t name[] = L"linux";
    wchar_t* args[] = {name, name, nullptr};
    return wmain(2, args);
}
