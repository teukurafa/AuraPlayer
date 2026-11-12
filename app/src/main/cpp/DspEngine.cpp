#include "DspEngine.h"
#include <algorithm>

DspEngine::DspEngine() {}

void DspEngine::init(int rate, int ch) {
    sampleRate = rate;
    channels = ch;
    setBass(0.0f);
    setClarity(0.0f);
    setEqBand(0, 0.0f);
    setEqBand(1, 0.0f);
    setEqBand(2, 0.0f);
}

void DspEngine::release() {
    bassFilter.reset();
    clarityFilter.reset();
    eqLow.reset();
    eqMid.reset();
    eqHigh.reset();
}

void DspEngine::process(float* buffer, int numFrames) {
    if (!enabled) return;
    for (int i = 0; i < numFrames * channels; i++) {
        float sample = buffer[i];
        // 3-Band EQ
        sample = eqLow.process(sample);
        sample = eqMid.process(sample);
        sample = eqHigh.process(sample);
        // Bass Boost
        sample = bassFilter.process(sample);
        // Clarity
        sample = clarityFilter.process(sample);
        // Soft clip untuk mencegah distorsi
        if (sample > 1.0f) sample = 1.0f;
        if (sample < -1.0f) sample = -1.0f;
        buffer[i] = sample;
    }
}

void DspEngine::setBass(float gainDb) {
    bassFilter.setLowShelf((float)sampleRate, 80.0f, 0.7f, gainDb);
}

void DspEngine::setClarity(float gainDb) {
    clarityFilter.setHighShelf((float)sampleRate, 4000.0f, 0.7f, gainDb);
}

void DspEngine::setEqBand(int band, float gainDb) {
    switch (band) {
        case 0: eqLow.setPeaking((float)sampleRate, 100.0f, 1.0f, gainDb); break;
        case 1: eqMid.setPeaking((float)sampleRate, 1000.0f, 1.0f, gainDb); break;
        case 2: eqHigh.setPeaking((float)sampleRate, 8000.0f, 1.0f, gainDb); break;
    }
}

void DspEngine::setEnabled(bool en) {
    enabled = en;
}
