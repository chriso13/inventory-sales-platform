package com.isp.reporting.render;

import java.util.ArrayList;
import java.util.List;

/** Axis range and tick values for a column chart: round numbers, always includes zero. */
public final class ChartScale {

    public final double min;
    public final double max;
    public final double step;

    private ChartScale(double min, double max, double step) {
        this.min = min;
        this.max = max;
        this.step = step;
    }

    public static ChartScale of(double dataMin, double dataMax, int targetTicks) {
        double lo = Math.min(0, dataMin);
        double hi = Math.max(0, dataMax);
        if (hi - lo < 1e-9) {
            hi = 1;
        }
        double raw = (hi - lo) / Math.max(1, targetTicks);
        double magnitude = Math.pow(10, Math.floor(Math.log10(raw)));
        double residual = raw / magnitude;
        double nice = residual <= 1 ? 1 : residual <= 2 ? 2 : residual <= 5 ? 5 : 10;
        double step = nice * magnitude;
        double min = Math.floor(lo / step + 1e-9) * step;
        double max = Math.ceil(hi / step - 1e-9) * step;
        if (max <= min) {
            max = min + step;
        }
        return new ChartScale(min, max, step);
    }

    public List<Double> ticks() {
        List<Double> t = new ArrayList<>();
        int n = (int) Math.round((max - min) / step);
        for (int i = 0; i <= n; i++) {
            t.add(min + i * step);
        }
        return t;
    }
}
