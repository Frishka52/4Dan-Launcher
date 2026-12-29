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

    Anim(int millis, double initial, DoubleConsumer onFrame) {
        this.millis = millis;
        this.onFrame = onFrame;
        value = from = target = initial;
        timer = new Timer(15, e -> step());
    }

    double get() { return value; }
    double target() { return target; }
    boolean running() { return timer.isRunning(); }

    void to(double next) { to(next, null); }
    void to(double next, Runnable onComplete) {
        this.onComplete = onComplete;
        if (next == target) return;
        from = value;
        target = next;
        start = System.nanoTime();
        timer.start();
    }

    void set(double next) {
        timer.stop();
        value = from = target = next;
        onFrame.accept(value);
    }

    private void step() {
        double progress = Math.min(1, (System.nanoTime() - start) / (millis * 1_000_000.0));
        double eased = 1 - Math.pow(1 - progress, 3);
        value = from + (target - from) * eased;
        if (progress >= 1) {
            value = target;
            timer.stop();
            onFrame.accept(value);
            if (onComplete != null) onComplete.run();
            return;
        }
        onFrame.accept(value);
    }
}