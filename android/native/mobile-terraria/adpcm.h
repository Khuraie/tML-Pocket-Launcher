#pragma once

#include "converter.h"
#include <array>
#include <istream>
#include <ostream>

namespace terraria {
// Terraria's PC streaming wave bank uses 70 bytes per channel per block.
constexpr int adpcmBytesPerChannel = 70;
constexpr int adpcmFramesPerBlock = (adpcmBytesPerChannel - 6) * 2;
struct AdpcmStreamResult {
    uint64_t encodedBytes = 0;
    uint32_t frames = 0;
};

class MsAdpcmStreamEncoder {
public:
    explicit MsAdpcmStreamEncoder(std::ostream &output);
    void feed(View pcm, int channels);
    AdpcmStreamResult finish();

private:
    void flushOut();

    std::ostream &output;
    int channels = 0;
    std::array<uint8_t, size_t(adpcmFramesPerBlock) * 4> pending{};
    size_t pendingBytes = 0;
    Bytes outBuf;
    uint64_t writtenBytes = 0;
    uint64_t totalBlocks = 0;
};

Bytes encodeMsAdpcm(View pcm, int channels);
AdpcmStreamResult encodeMsAdpcmStream(std::istream &pcmInput, uint64_t pcmSize, int channels, std::ostream &output);
}
