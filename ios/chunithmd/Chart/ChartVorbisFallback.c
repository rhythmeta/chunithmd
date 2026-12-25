#include "ChartBridging.h"
#include <stdlib.h>

extern int stb_vorbis_decode_memory(const unsigned char *mem, int len, int *channels,
                                    int *sample_rate, short **output);

int32_t chunithm_decode_vorbis(const uint8_t *data, int32_t length, int16_t **outSamples,
                               int32_t *outFrames, int32_t *outChannels, int32_t *outRate) {
    if (data == NULL || length <= 0 || outSamples == NULL || outFrames == NULL ||
        outChannels == NULL || outRate == NULL) {
        return 0;
    }
    int channels = 0;
    int rate = 0;
    short *output = NULL;
    int frames = stb_vorbis_decode_memory((const unsigned char *)data, (int)length,
                                          &channels, &rate, &output);
    if (frames <= 0 || output == NULL || channels <= 0 || rate <= 0) {
        if (output != NULL) free(output);
        return 0;
    }
    *outSamples = (int16_t *)output;
    *outFrames = (int32_t)frames;
    *outChannels = (int32_t)channels;
    *outRate = (int32_t)rate;
    return 1;
}

void chunithm_free_vorbis(int16_t *samples) {
    free(samples);
}
