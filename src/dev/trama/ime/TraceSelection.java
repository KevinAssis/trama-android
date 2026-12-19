package dev.trama.ime;

final class TraceSelection<T> {
    private T selected;
    private float farthest;

    T update(T target, float radius, boolean core, float tolerance) {
        boolean returning = radius < farthest - tolerance;
        if (target != null && core && (selected == null || !returning)) {
            selected = target;
            farthest = radius;
        } else if (selected != null) {
            farthest = Math.max(farthest, radius);
        }
        return selected;
    }

    void reset() {
        selected = null;
        farthest = 0;
    }
}
