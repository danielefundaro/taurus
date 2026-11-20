package com.fundaro.zodiac.taurus.utils.pdf;

/**
 * A rectangle in fractions of the width and the height of a page or of an image, from the top left corner.
 */
public record PageArea(double x, double y, double width, double height) {
    /** The whole page or image. */
    public static final PageArea WHOLE = new PageArea(0, 0, 1, 1);

    /** The left strip of the area, {@code fraction} of its width wide. */
    public PageArea leftStrip(double fraction) {
        return new PageArea(x, y, width * fraction, height);
    }

    /**
     * The same area before the image was turned clockwise {@code quarterTurns} times: a point (u, v) of the turned image
     * comes from the point (v, 1 - u) of the image before each turn.
     */
    public PageArea beforeTurns(int quarterTurns) {
        PageArea area = this;
        for (int turn = 0; turn < Math.floorMod(quarterTurns, 4); turn++) {
            area = new PageArea(area.y, 1 - area.x - area.width, area.height, area.width);
        }
        return area;
    }
}
