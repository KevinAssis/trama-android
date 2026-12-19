package dev.trama.ime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class GestureLayout {
    static final class Target {
        final float x, y, width, height;
        final int lane, rank;

        Target(float x, float y, float width, float height, int lane, int rank) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.lane = lane;
            this.rank = rank;
        }
    }

    static List<Target> floating(float width, float height, float edge, float hub,
                                 float font, float spacing, float density) {
        float desired = Math.max(23 * density, font * 1.23f + spacing);
        int columns = Math.max(4, (int) ((width - 2 * edge) / desired));
        int rows = Math.max(3, (int) (height / desired));
        float cellWidth = (width - 2 * edge) / columns;
        float cellHeight = height / rows;
        float boxWidth = Math.max(16 * density, cellWidth - spacing * .53f);
        float boxHeight = Math.max(16 * density, cellHeight - spacing * .53f);
        List<Target> result = new ArrayList<>();
        for (int row = 0; row < rows; row++) {
            float y = cellHeight * (row + .5f);
            for (int col = 0; col < columns; col++) {
                float x = edge + cellWidth * (col + .5f);
                float dx = Math.max(0, Math.abs(x - width / 2) - boxWidth / 2);
                float dy = Math.max(0, Math.abs(y - height / 2) - boxHeight / 2);
                if (Math.hypot(dx, dy) > hub + 3 * density)
                    result.add(new Target(x, y, boxWidth, boxHeight, -1, -1));
            }
        }
        result.sort(Comparator.comparingDouble(target ->
            Math.hypot(target.x - width / 2, target.y - height / 2)));
        return result;
    }

    static List<Target> radial(float width, float height, float hub,
                               float font, float spacing, float density) {
        float glyph = Math.max(17 * density, font * 1.15f);
        float start = hub + glyph * 1.15f;
        float step = Math.max(glyph + 2 * density, glyph + spacing * .42f);
        float offset = glyph * .52f + spacing * .12f;
        float direction = (float) Math.atan2(height, width);
        float[] angles = {-direction, direction, (float) Math.PI - direction, (float) Math.PI + direction};
        List<Target> result = new ArrayList<>();
        for (int rank = 0; rank < 10; rank++) {
            float distance = start + rank * step;
            for (int arm = 0; arm < angles.length; arm++) {
                float u = (float) Math.cos(angles[arm]);
                float v = (float) Math.sin(angles[arm]);
                for (int side = 0; side < 2; side++) {
                    float shift = side == 0 ? -offset : offset;
                    float x = width / 2 + u * distance - v * shift;
                    float y = height / 2 + v * distance + u * shift;
                    float margin = glyph / 2 + density;
                    if (x < margin || x > width - margin || y < margin || y > height - margin) continue;
                    result.add(new Target(x, y, glyph, glyph, arm * 2 + side, rank));
                }
            }
        }
        return result;
    }
}
