#ifndef AURAPLAYER_BIQUAD_H
#define AURAPLAYER_BIQUAD_H

class Biquad {
public:
    Biquad();
    void setPeaking(float sampleRate, float freq, float Q, float gainDb);
    void setLowShelf(float sampleRate, float freq, float Q, float gainDb);
    void setHighShelf(float sampleRate, float freq, float Q, float gainDb);
    float process(float input);
    void reset();

private:
    float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f, a1 = 0.0f, a2 = 0.0f;
    float x1 = 0.0f, x2 = 0.0f, y1 = 0.0f, y2 = 0.0f;
};

#endif // AURAPLAYER_BIQUAD_H
