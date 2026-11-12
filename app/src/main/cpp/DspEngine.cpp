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
    
    // DEBUG: Jika bassGain > 0, paksa efek ekstrem (2x gain)
    // Ini untuk memastikan process() benar-benar mengubah buffer
    if (bassGain > 0.0f) {
        for (int i = 0; i < numFrames * channels; i++) {
            buffer[i] = buffer[i] * 2.0f; // Paksa 2x lebih keras
            if (buffer[i] > 1.0f) buffer[i] = 1.0f;
            if (buffer[i] < -1.0f) buffer[i] = -1.0f;
        }
        return; // Skip filter, kita hanya uji apakah process() dipanggil
    }
    
    // Jika semua flat, passthrough
    if (bassGain == 0.0f && clarityGain == 0.0f && 
        eqLowGain == 0.0f && eqMidGain == 0.0f && eqHighGain == 0.0f) {
        return;
    }
    
    for (int i = 0; i < numFrames * channels; i++) {
        float sample = buffer[i];
        sample = eqLow.process(sample);
        sample = eqMid.process(sample);
        sample = eqHigh.process(sample);
        sample = bassFilter.process(sample);
        sample = clarityFilter.process(sample);
        if (sample > 1.0f) sample = 1.0f;
        if (sample < -1.0f) sample = -1.0f;
        buffer[i] = sample;
    }
}

void DspEngine::setBass(float gainDb) {
    bassGain = gainDb;
    bassFilter.setLowShelf((float)sampleRate, 80.0f, 0.7f, gainDb);
}

void DspEngine::setClarity(float gainDb) {
    clarityGain = gainDb;
    clarityFilter.setHighShelf((float)sampleRate, 4000.0f, 0.7f, gainDb);
}

void DspEngine::setEqBand(int band, float gainDb) {
    switch (band) {
        case 0: 
            eqLowGain = gainDb;
            eqLow.setPeaking((float)sampleRate, 100.0f, 1.0f, gainDb); 
            break;
        case 1: 
            eqMidGain = gainDb;
            eqMid.setPeaking((float)sampleRate, 1000.0f, 1.0f, gainDb); 
            break;
        case 2: 
            eqHighGain = gainDb;
            eqHigh.setPeaking((float)sampleRate, 8000.0f, 1.0f, gainDb); 
            break;
    }
}

void DspEngine::setEnabled(bool en) {
    enabled = en;
}
