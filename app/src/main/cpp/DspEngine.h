#ifndef AURAPLAYER_DSPENGINE_H
#define AURAPLAYER_DSPENGINE_H

#include "Biquad.h"

class DspEngine {
public:
    DspEngine();
    void init(int sampleRate, int channels);
    void release();
    void process(float* buffer, int numFrames);
    
    void setBass(float gainDb);
    void setClarity(float gainDb);
    void setEqBand(int band, float gainDb);
    void setEnabled(bool enabled);
    
private:
    Biquad bassFilter;
    Biquad clarityFilter;
    Biquad eqLow;
    Biquad eqMid;
    Biquad eqHigh;
    
    int sampleRate = 44100;
    int channels = 2;
    bool enabled = true;
    
    // Simpan nilai gain untuk cek "flat"
    float bassGain = 0.0f;
    float clarityGain = 0.0f;
    float eqLowGain = 0.0f;
    float eqMidGain = 0.0f;
    float eqHighGain = 0.0f;
};

#endif // AURAPLAYER_DSPENGINE_H
