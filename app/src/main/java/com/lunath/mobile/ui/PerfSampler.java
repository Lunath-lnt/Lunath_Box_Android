package com.lunath.mobile.ui;

import android.os.SystemClock;
import android.view.Choreographer;

import com.lunath.mobile.core.PerfTierController;

/**
 * Real frame-interval sampler driven by android.view.Choreographer.
 * Feeds actual frameTimeNanos deltas to PerfTierController only while started (foreground resumed).
 */
public final class PerfSampler {
    private final PerfTierController controller;
    private final Runnable onTierChanged;
    private boolean running = false;
    private long lastFrameNs = -1L;
    private PerfTierController.Tier lastNotifiedTier;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!running) {
                return;
            }
            if (lastFrameNs > 0L) {
                double deltaMs = (frameTimeNanos - lastFrameNs) / 1_000_000.0;
                controller.onFrame(deltaMs, SystemClock.elapsedRealtime());
            }
            lastFrameNs = frameTimeNanos;
            PerfTierController.Tier nowTier = controller.getEffectiveTier();
            if (nowTier != lastNotifiedTier) {
                lastNotifiedTier = nowTier;
                if (onTierChanged != null) {
                    onTierChanged.run();
                }
            }
            if (running) {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    };

    public PerfSampler(PerfTierController controller, Runnable onTierChanged) {
        this.controller = controller;
        this.onTierChanged = onTierChanged;
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        lastFrameNs = -1L;
        lastNotifiedTier = controller.getEffectiveTier();
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    public void stop() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(frameCallback);
    }

    public boolean isRunning() {
        return running;
    }
}
