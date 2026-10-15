package dev.afterglow.core;

import java.util.List;
import java.util.Map;

/** The values of a pack's live (mood) options as the custom uniform pool reads them: one number each, in order. */
public final class LiveOptions {
    private LiveOptions() {}

    /** values are the options set away from their defaults; defaults are every option's default. */
    public static double[] values(List<String> names, Map<String, String> values, Map<String, String> defaults) {
        double[] out = new double[names.size()];
        for (int i = 0; i < out.length; i++) {
            String name = names.get(i);
            String value = values.get(name);
            out[i] = number(value != null ? value : defaults.getOrDefault(name, "0"));
        }
        return out;
    }

    /** An option value as a number: true is 1, false and anything unreadable 0. */
    public static double number(String value) {
        if (value.equals("true")) {
            return 1;
        }
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
