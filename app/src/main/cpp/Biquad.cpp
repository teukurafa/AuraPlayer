#include "Biquad.h"
#include <cmath>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

Biquad::Biquad() { reset(); }

void Biquad::setPeaking(float sampleRate, float freq, float Q, float gainDb) {
    float A = powf(10.0f, gainDb / 40.0f);
    float w0 = 2.0f * M_PI * freq / sampleRate;
    float alpha = sinf(w0) / (2.0f * Q);
    
    float b0_ = 1.0f + alpha * A;
    float b1_ = -2.0f * cosf(w0);
    float b2_ = 1.0f - alpha * A;
    float a0_ = 1.0f + alpha / A;
    float a1_ = -2.0f * cosf(w0);
    float a2_ = 1.0f - alpha / A;
    
    b0 = b0_ / a0_;
    b1 = b1_ / a0_;
    b2 = b2_ / a0_;
    a1 = a1_ / a0_;
    a2 = a2_ / a0_;
}

void Biquad::setLowShelf(float sampleRate, float freq, float Q, float gainDb) {
    float A = powf(10.0f, gainDb / 40.0f);
    float w0 = 2.0f * M_PI * freq / sampleRate;
    float alpha = sinf(w0) / (2.0f * Q);
    float cosw0 = cosf(w0);
    float sqrtA = sqrtf(A);
    
    float b0_ = A * ((A + 1.0f) - (A - 1.0f) * cosw0 + 2.0f * sqrtA * alpha);
    float b1_ = 2.0f * A * ((A - 1.0f) - (A + 1.0f) * cosw0);
    float b2_ = A * ((A + 1.0f) - (A - 1.0f) * cosw0 - 2.0f * sqrtA * alpha);
    float a0_ = (A + 1.0f) + (A - 1.0f) * cosw0 + 2.0f * sqrtA * alpha;
    float a1_ = -2.0f * ((A - 1.0f) + (A + 1.0f) * cosw0);
    float a2_ = (A + 1.0f) + (A - 1.0f) * cosw0 - 2.0f * sqrtA * alpha;
    
    b0 = b0_ / a0_;
    b1 = b1_ / a0_;
    b2 = b2_ / a0_;
    a1 = a1_ / a0_;
    a2 = a2_ / a0_;
}

void Biquad::setHighShelf(float sampleRate, float freq, float Q, float gainDb) {
    float A = powf(10.0f, gainDb / 40.0f);
    float w0 = 2.0f * M_PI * freq / sampleRate;
    float alpha = sinf(w0) / (2.0f * Q);
    float cosw0 = cosf(w0);
    float sqrtA = sqrtf(A);
    
    float b0_ = A * ((A + 1.0f) + (A - 1.0f) * cosw0 + 2.0f * sqrtA * alpha);
    float b1_ = -2.0f * A * ((A - 1.0f) + (A + 1.0f) * cosw0);
    float b2_ = A * ((A + 1.0f) + (A - 1.0f) * cosw0 - 2.0f * sqrtA * alpha);
    float a0_ = (A + 1.0f) - (A - 1.0f) * cosw0 + 2.0f * sqrtA * alpha;
    float a1_ = 2.0f * ((A - 1.0f) - (A + 1.0f) * cosw0);
    float a2_ = (A + 1.0f) - (A - 1.0f) * cosw0 - 2.0f * sqrtA * alpha;
    
    b0 = b0_ / a0_;
    b1 = b1_ / a0_;
    b2 = b2_ / a0_;
    a1 = a1_ / a0_;
    a2 = a2_ / a0_;
}

float Biquad::process(float input) {
    float output = b0 * input + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
    x2 = x1;
    x1 = input;
    y2 = y1;
    y1 = output;
    return output;
}

void Biquad::reset() {
    x1 = x2 = y1 = y2 = 0.0f;
}
