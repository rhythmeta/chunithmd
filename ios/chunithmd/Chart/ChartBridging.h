#ifndef CHUNITHMD_CHART_BRIDGING_H
#define CHUNITHMD_CHART_BRIDGING_H

#include <stdint.h>

/// Decodes a complete Ogg Vorbis file with the bundled software decoder (stb_vorbis).
/// Returns non-zero on success and stores a malloc'd interleaved stereo/mono int16 buffer in
/// `outSamples` (frames = samples per channel in `outFrames`). Free with chunithm_free_vorbis.
int32_t chunithm_decode_vorbis(const uint8_t *data, int32_t length,
                               int16_t **outSamples, int32_t *outFrames,
                               int32_t *outChannels, int32_t *outRate);
void chunithm_free_vorbis(int16_t *samples);

#endif
