package com.fourdan.launcher;
import javax.swing.Timer;
import java.util.function.DoubleConsumer;

final class Anim {
    static final int HOVER = 130;
    static final int SHORT = 180;
    static final int PAGE = 230;
    private final Timer timer;
    private final DoubleConsumer onFrame;
    private final int millis;
    private double value;
    private double from;
    private double target;
    private long start;
    private Runnable onComplete;
    private long maxStep;
    private long last;
    private long elapsed;

    Anim(int millis, double initial, DoubleConsumer onFrame) {
        this.millis = millis;
        this.onFrame = onFrame;
        value = from = target = initial;
        timer = new Timer(15, e -> step());
    }

    Anim everyFrame() { maxStep = 25_000_000L; return this; }

    double get() { return value; }
    double target() { return target; }
    boolean running() { return timer.isRunning(); }

    void to(double next) { to(next, null); }
    void to(double next, Runnable onComplete) {
        this.onComplete = onComplete;
        if (next == target) {
            if (!timer.isRunning()) finishImmediately();
            return;
        }
        from = value;
        target = next;
        start = last = System.nanoTime();
        elapsed = 0;
        timer.start();
    }

    void set(double next) {
        timer.stop();
        onComplete = null;
        value = from = target = next;
        onFrame.accept(value);
    }

    private void finishImmediately() {
        Runnable callback = onComplete;
        onComplete = null;
        onFrame.accept(value);
        if (callback != null) callback.run();
    }

    private void step() {
        long now = System.nanoTime();
        elapsed = maxStep == 0 ? now - start : elapsed + Math.min(maxStep, now - last);
        last = now;
        double progress = Math.min(1, elapsed / (millis * 1_000_000.0));
        double eased = 1 - Math.pow(1 - progress, 3);
        value = from + (target - from) * eased;
        if (progress >= 1) {
            value = target;
            timer.stop();
            onFrame.accept(value);
            Runnable callback = onComplete;
            onComplete = null;
            if (callback != null) callback.run();
            return;
        }
        onFrame.accept(value);
    }
}