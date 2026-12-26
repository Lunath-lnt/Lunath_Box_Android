package com.lunath.mobile.ui;

import android.animation.TimeInterpolator;

/**
 * Damped harmonic spring time interpolator. Pure math, unit-testable on JVM.
 */
public class SpringInterpolator implements TimeInterpolator {
    private final double dampingRatio;
    private final double omega;
    private final double omegaD;
    private final double envelope;
    private final double endValue;
    private static final double TIME_SCALE = 0.62;

    public SpringInterpolator() {
        this(0.78, 11.0);
    }

    public SpringInterpolator(double dampingRatio) {
        this(dampingRatio, 11.0);
    }

    public SpringInterpolator(double dampingRatio, double angularFrequency) {
        this.dampingRatio = dampingRatio;
        this.omega = angularFrequency;
        this.omegaD = angularFrequency * Math.sqrt(Math.max(0.0001, 1.0 - dampingRatio * dampingRatio));
        this.envelope = dampingRatio * angularFrequency / this.omegaD;
        this.endValue = raw(TIME_SCALE);
    }

    private double raw(double t) {
        double decay = Math.exp(-dampingRatio * omega * t);
        return 1.0 - decay * (Math.cos(omegaD * t) + envelope * Math.sin(omegaD * t));
    }

    @Override
    public float getInterpolation(float input) {
        if (Float.isNaN(input) || input <= 0f) {
            return 0f;
        }
        if (input >= 1f) {
            return 1f;
        }
        double v = raw(input * TIME_SCALE) / endValue;
        return (float) v;
    }
}
