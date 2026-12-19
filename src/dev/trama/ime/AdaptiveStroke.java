package dev.trama.ime;

import java.util.function.Consumer;
import java.util.function.Predicate;

/** Distinguishes deliberate stops and turns from keys crossed on the way to another target. */
final class AdaptiveStroke<T> {
    private final Consumer<T> emit;
    private final float dwellRadius;
    private final Predicate<T> allowFallback;
    private T visit;
    private T fallback;
    private boolean emittedOnLeg;
    private boolean start;
    private float entryX, entryY, bestX, bestY, bestDistance;
    private long nearSince;
    private float dwellX, dwellY;
    private boolean lingered;
    private float lastX, lastY;
    private float leadX, leadY;
    private boolean hasLead;
    private final float[] pathX = new float[12];
    private final float[] pathY = new float[12];
    private int pathPoints;

    AdaptiveStroke(float dwellRadius, Predicate<T> allowFallback, Consumer<T> emit) {
        this.dwellRadius = dwellRadius;
        this.allowFallback = allowFallback;
        this.emit = emit;
    }

    void begin(T target, float x, float y, double distance, long time) {
        reset();
        lastX = x;
        lastY = y;
        update(target, x, y, distance, time, true);
        start = target != null;
    }

    void update(T target, float x, float y, double distance, long time, boolean sampled) {
        if (target != visit) {
            finishVisit(x, y, false);
            visit = target;
            entryX = lastX;
            entryY = lastY;
            bestDistance = Float.POSITIVE_INFINITY;
            nearSince = -1;
            lingered = start = hasLead = false;
            pathPoints = 0;
        }
        if (visit != null) {
            if (!hasLead && Math.hypot(x - entryX, y - entryY) >= shoulder()) {
                leadX = x;
                leadY = y;
                hasLead = true;
            }
            if (pathPoints == 0 || x != lastX || y != lastY) {
                pathX[pathPoints % pathX.length] = x;
                pathY[pathPoints % pathY.length] = y;
                pathPoints++;
            }
            if (distance < bestDistance) {
                bestDistance = (float) distance;
                bestX = x;
                bestY = y;
            }
            if (distance <= .52) {
                if (nearSince < 0 || Math.hypot(x - dwellX, y - dwellY) > dwellRadius) {
                    nearSince = time;
                    dwellX = x;
                    dwellY = y;
                } else if (sampled && time - nearSince >= 42) {
                    lingered = true;
                }
            } else {
                nearSince = -1;
            }
        }
        lastX = x;
        lastY = y;
    }

    T highlight() { return visit == null ? fallback : visit; }

    void edge(float x, float y) {
        finishVisit(x, y, false);
        reset();
        lastX = x;
        lastY = y;
    }

    void lift(float x, float y) {
        finishVisit(x, y, true);
        if (!emittedOnLeg && fallback != null) emit.accept(fallback);
        reset();
    }

    private void finishVisit(float x, float y, boolean terminal) {
        if (visit == null) return;
        boolean aimed = bestDistance <= .66;
        boolean turn = aimed && (turnsAtBestPoint(x, y) || bendsAcrossVisit(x, y));
        if (start || lingered || turn || (terminal && aimed)) {
            emit.accept(visit);
            emittedOnLeg = true;
            fallback = null;
        } else if (aimed && !emittedOnLeg && allowFallback.test(visit)) {
            fallback = visit;
        }
        visit = null;
    }

    private boolean turnsAtBestPoint(float x, float y) {
        float ax = bestX - entryX, ay = bestY - entryY;
        float bx = x - bestX, by = y - bestY;
        double incoming = Math.hypot(ax, ay);
        double outgoing = Math.hypot(bx, by);
        return incoming >= dwellRadius / 2 && outgoing >= dwellRadius / 2
            && (ax * bx + ay * by) / (incoming * outgoing) < .79;
    }

    private float shoulder() { return 2.7f * dwellRadius; }

    private boolean bendsAcrossVisit(float x, float y) {
        if (!hasLead) return false;
        float ax = leadX - entryX, ay = leadY - entryY;
        double incoming = Math.hypot(ax, ay);
        for (int age = 1; age <= Math.min(pathPoints, pathX.length); age++) {
            int index = (pathPoints - age) % pathX.length;
            float bx = x - pathX[index], by = y - pathY[index];
            double outgoing = Math.hypot(bx, by);
            if (outgoing < shoulder()) continue;
            return (ax * bx + ay * by) / (incoming * outgoing) < .991;
        }
        return false;
    }

    void reset() {
        visit = fallback = null;
        emittedOnLeg = start = false;
        lingered = false;
        bestDistance = Float.POSITIVE_INFINITY;
        nearSince = -1;
    }
}
