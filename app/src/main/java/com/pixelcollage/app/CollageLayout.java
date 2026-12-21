package com.pixelcollage.app;

import android.graphics.RectF;
import android.util.Size;

import java.util.ArrayList;
import java.util.List;

/** Rows of equal-height photos, each filling the entire canvas width. */
final class CollageLayout {
    final double preferredWidth;
    final double heightRatio;
    private final List<RectF> normalizedCells = new ArrayList<>();

    CollageLayout(List<Size> photos, int columns) {
        double widestRow = 0;
        double top = 0;
        for (int start = 0; start < photos.size(); start += columns) {
            int end = Math.min(start + columns, photos.size());
            double aspectSum = 0;
            int tallest = 0;
            for (int index = start; index < end; index++) {
                Size photo = photos.get(index);
                aspectSum += aspect(photo);
                tallest = Math.max(tallest, photo.getHeight());
            }
            widestRow = Math.max(widestRow, tallest * aspectSum);
            double bottom = top + 1 / aspectSum;
            double left = 0;
            for (int index = start; index < end; index++) {
                double right = index == end - 1 ? 1 : left + aspect(photos.get(index)) / aspectSum;
                normalizedCells.add(new RectF((float) left, (float) top, (float) right, (float) bottom));
                left = right;
            }
            top = bottom;
        }
        preferredWidth = widestRow;
        heightRatio = top;
    }

    private static double aspect(Size size) {
        return (double) size.getWidth() / size.getHeight();
    }

    Size exportSize(int maxEdge, long pixelBudget) {
        double width = Math.min(preferredWidth, maxEdge / Math.max(1, heightRatio));
        width = Math.min(width, Math.sqrt(pixelBudget / heightRatio));
        return new Size(Math.max(1, (int) Math.round(width)),
                Math.max(1, (int) Math.round(width * heightRatio)));
    }

    RectF cell(int index, int width, int height) {
        RectF cell = normalizedCells.get(index);
        // Round shared boundaries to the same integer pixels to prevent seams.
        return new RectF(Math.round(cell.left * width),
                Math.round(cell.top / heightRatio * height),
                Math.round(cell.right * width),
                Math.round(cell.bottom / heightRatio * height));
    }
}
