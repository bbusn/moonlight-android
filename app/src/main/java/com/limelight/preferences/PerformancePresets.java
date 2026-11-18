package com.limelight.preferences;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The modes offered under the balance gauge. Four of them decide every setting
 * that trades picture quality against responsiveness and data, and lock those
 * settings; the fifth leaves them to the user. Free of Android classes so the
 * values can be checked on a desktop (tools/tests/PresetChecks.java).
 */
public final class PerformancePresets {
    private PerformancePresets() {}

    /** Preference holding the chosen mode. Absent means custom: an update changes nothing by itself. */
    public static final String PREFERENCE = "performance_mode";
    /** The custom values as they were when a preset last replaced them. */
    public static final String SAVED_CUSTOM_PREFERENCE = "performance_custom_values";

    public static final String MAX_PERFORMANCE = "max_performance";
    /** What version 323 stored for the mode now called maximum performance. */
    private static final String LEGACY_TURBO = "turbo";
    public static final String PERFORMANCE = "performance";
    public static final String QUALITY = "quality";
    public static final String MAX_QUALITY = "max_quality";
    public static final String CUSTOM = "custom";

    /** Left to right, as the buttons are shown. */
    public static final String[] MODES = {MAX_PERFORMANCE, PERFORMANCE, QUALITY, MAX_QUALITY, CUSTOM};

    public static final String RESOLUTION = "list_resolution";
    public static final String FPS = "list_fps";
    public static final String BITRATE = "seekbar_bitrate_kbps";
    public static final String HDR = "checkbox_enable_hdr";

    /**
     * Every setting a preset decides and locks, in screen order: the ones that
     * carry a quality or performance symbol. The bitrate is an integer, lists
     * are strings, checkboxes are booleans.
     */
    public static final String[] KEYS = {
            RESOLUTION,
            FPS,
            BITRATE,
            "checkbox_adaptive_bitrate",
            "checkbox_adaptive_resolution",
            "list_quality_cap",
            "video_format",
            "list_vsync",
            "frame_pacing",
            "checkbox_async_lfr",
            "checkbox_ultra_low_latency",
            HDR,
            "checkbox_full_range",
            "checkbox_unlock_fps",
            "checkbox_reduce_refresh_rate",
            "checkbox_enable_sops",
            "list_audio_config",
            "checkbox_enable_audiofx",
            "checkbox_microphone_opus",
    };

    private static final long PIXELS_1080P = 1920L * 1080;
    /** Frames a second in the highest mode; the three others stream at 60. */
    private static final int MAX_QUALITY_FPS = 90;
    /** Where the four presets sit on the balance gauge, from 0 (performance) to 100 (quality). */
    private static final int[] GAUGE_ANCHORS = {0, 25, 50, 100};

    /** The application's bitrate table (PreferenceConfiguration.getDefaultBitrate). */
    public interface DefaultBitrate {
        int kbps(String resolution, String fps);
    }

    /** What this device offers, as the settings screen lists it. */
    public static final class Device {
        /** Values of the resolution list, "WIDTHxHEIGHT". */
        public final String[] resolutions;
        /** Values of the frame rate list. */
        public final String[] frameRates;
        /** Whether the HDR setting exists and can be switched on here. */
        public final boolean hdr;

        public Device(String[] resolutions, String[] frameRates, boolean hdr) {
            this.resolutions = resolutions;
            this.frameRates = frameRates;
            this.hdr = hdr;
        }
    }

    public static String normalise(String mode) {
        if (LEGACY_TURBO.equals(mode)) {
            return MAX_PERFORMANCE;
        }
        for (String known : MODES) {
            if (known.equals(mode)) {
                return known;
            }
        }
        return CUSTOM;
    }

    public static boolean isPreset(String mode) {
        return !CUSTOM.equals(normalise(mode));
    }

    public static boolean decides(String key) {
        for (String known : KEYS) {
            if (known.equals(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The value of every key of KEYS in a preset.
     *
     * Maximum performance holds a stream on the weakest connection: the
     * lowest bitrate, every data saving at its strongest, and the decoder's
     * low latency options. Performance is the stable everyday choice: a
     * quarter of the usual bitrate, with the savings that stay hard to see.
     * Quality spends half the usual bitrate and keeps only the saving that
     * cannot be seen. Maximum quality streams 90 frames a second at the usual
     * bitrate and spends whatever improves the picture.
     *
     * Every mode asks for 1920x1080: the host's desktop then keeps the size
     * and scale its owner set, and a narrow connection is met by encoding
     * fewer pixels (adaptive resolution), not by a smaller desktop. The three
     * lower modes stream at 60 frames a second on a display slowed to 60 Hz,
     * with frames handed over one per refresh: a 60 FPS stream on a 90 Hz panel
     * otherwise shows frames for one refresh, then two, and a late frame is
     * dropped instead of shown next. Surround sound and full range video are
     * in no preset: the first depends on the host's audio device and on what
     * plays the sound here, the second loses detail on a display that shows
     * it wrongly.
     */
    public static Map<String, Object> values(String mode, Device device, DefaultBitrate bitrate) {
        mode = normalise(mode);
        if (CUSTOM.equals(mode)) {
            throw new IllegalArgumentException("the custom mode has no values of its own");
        }
        boolean turbo = MAX_PERFORMANCE.equals(mode);
        boolean performance = PERFORMANCE.equals(mode);
        boolean quality = QUALITY.equals(mode);
        boolean max = MAX_QUALITY.equals(mode);

        String resolution = largestResolutionWithin(device.resolutions, PIXELS_1080P);
        String fps = max ? frameRateUpTo(device.frameRates, MAX_QUALITY_FPS) : "60";
        int share = turbo ? 10 : performance ? 25 : quality ? 50 : 100;

        Map<String, Object> values = new LinkedHashMap<>();
        values.put(RESOLUTION, resolution);
        values.put(FPS, fps);
        values.put(BITRATE, bitrateFor(bitrate.kbps(resolution, fps), share));
        // Only ever lowers the bitrate when the connection cannot carry it.
        values.put("checkbox_adaptive_bitrate", true);
        values.put("checkbox_adaptive_resolution", turbo || performance);
        values.put("list_quality_cap", turbo ? "3" : performance ? "2" : quality ? "1" : "0");
        values.put("video_format", "auto");
        values.put("list_vsync", "auto");
        values.put("frame_pacing", max ? "smoothness" : "balanced");
        values.put("checkbox_async_lfr", false);
        values.put("checkbox_ultra_low_latency", turbo);
        values.put(HDR, max && device.hdr);
        // Experimental, and loses detail on a device that shows full range wrongly.
        values.put("checkbox_full_range", false);
        values.put("checkbox_unlock_fps", false);
        values.put("checkbox_reduce_refresh_rate", !max);
        values.put("checkbox_enable_sops", true);
        values.put("list_audio_config", "2");
        values.put("checkbox_enable_audiofx", false);
        // Uncompressed voice is the one upload the highest mode can still spend.
        values.put("checkbox_microphone_opus", !max);
        return values;
    }

    private static boolean flag(Map<String, Object> values, String key, boolean missing) {
        Object value = values.get(key);
        return value instanceof Boolean ? (Boolean) value : missing;
    }

    private static String text(Map<String, Object> values, String key, String missing) {
        Object value = values.get(key);
        return value instanceof String ? (String) value : missing;
    }

    private static double log2(double value) {
        return Math.log(Math.max(0.001, value)) / Math.log(2);
    }

    /**
     * How far a set of settings leans towards picture quality: higher is more
     * quality, lower more performance. Every setting of KEYS counts, the
     * picture's pixels per second and the bitrate most. Missing settings take
     * the application's defaults.
     */
    public static double score(Map<String, Object> values) {
        long pixels = pixelsOf(text(values, RESOLUTION, "1280x720"));
        int fps = 60;
        try {
            fps = Integer.parseInt(text(values, FPS, "60"));
        } catch (NumberFormatException ignored) {
            // Keep 60.
        }
        Object kbps = values.get(BITRATE);
        double score = 20 * log2(Math.max(1, pixels) * (double) Math.max(1, fps) / (PIXELS_1080P * 60d))
                + 10 * log2((kbps instanceof Integer ? (Integer) kbps : 10000) / 20000d);
        int cap = 0;
        try {
            cap = Integer.parseInt(text(values, "list_quality_cap", "0"));
        } catch (NumberFormatException ignored) {
            // Keep no cap.
        }
        score -= 4 * cap;
        score -= flag(values, "checkbox_adaptive_resolution", false) ? 4 : 0;
        score -= flag(values, "checkbox_adaptive_bitrate", true) ? 2 : 0;
        String pacing = text(values, "frame_pacing", "latency");
        score += "latency".equals(pacing) ? -4 : "smoothness".equals(pacing) ? 4 : 0;
        String vsync = text(values, "list_vsync", "auto");
        score += "on".equals(vsync) ? 2 : "off".equals(vsync) ? -2 : 0;
        String format = text(values, "video_format", "auto");
        score -= "forceav1".equals(format) || "forceh265".equals(format) ? 1 : 0;
        score -= flag(values, "checkbox_async_lfr", false) ? 2 : 0;
        score -= flag(values, "checkbox_ultra_low_latency", false) ? 2 : 0;
        score -= flag(values, "checkbox_unlock_fps", false) ? 1 : 0;
        score += flag(values, HDR, false) ? 5 : 0;
        score += flag(values, "checkbox_full_range", false) ? 1 : 0;
        score += flag(values, "checkbox_reduce_refresh_rate", false) ? 1 : 0;
        score += flag(values, "checkbox_enable_sops", true) ? 1 : 0;
        String audio = text(values, "list_audio_config", "2");
        score += "71".equals(audio) ? 3 : "51".equals(audio) ? 2 : 0;
        score += flag(values, "checkbox_enable_audiofx", false) ? 1 : 0;
        score -= flag(values, "checkbox_microphone_opus", true) ? 2 : 0;
        return score;
    }

    /** The scores of the four presets on this device, in the order of MODES. */
    public static double[] anchors(Device device, DefaultBitrate bitrate) {
        double[] scores = new double[GAUGE_ANCHORS.length];
        for (int i = 0; i < scores.length; i++) {
            scores[i] = score(values(MODES[i], device, bitrate));
            if (i > 0) {
                // A device that offers little (one size, one bitrate step) may tie two modes.
                scores[i] = Math.max(scores[i], scores[i - 1]);
            }
        }
        return scores;
    }

    /**
     * Where a score sits on the gauge: each preset has its own place (the
     * lowest at the performance end, the highest at the quality end, quality
     * in the middle), and custom settings fall between the presets they lie
     * between.
     */
    public static int position(double score, double[] anchors) {
        if (score <= anchors[0]) {
            return GAUGE_ANCHORS[0];
        }
        for (int i = 1; i < anchors.length; i++) {
            if (score <= anchors[i]) {
                double span = anchors[i] - anchors[i - 1];
                double share = span <= 0 ? 1 : (score - anchors[i - 1]) / span;
                return (int) Math.round(GAUGE_ANCHORS[i - 1] + share * (GAUGE_ANCHORS[i] - GAUGE_ANCHORS[i - 1]));
            }
        }
        return GAUGE_ANCHORS[GAUGE_ANCHORS.length - 1];
    }

    /** `share` percent of the table's bitrate, in steps of 500 kbps within the slider's range. */
    static int bitrateFor(int tableKbps, int share) {
        long kbps = Math.round(tableKbps * (double) share / 100 / 500) * 500;
        return (int) Math.max(500, Math.min(150000, kbps));
    }

    static long pixelsOf(String resolution) {
        try {
            String[] parts = resolution.split("x");
            return Long.parseLong(parts[0]) * Long.parseLong(parts[1]);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** The offered resolution with the most pixels within `maxPixels`, or the smallest one offered. */
    static String largestResolutionWithin(String[] offered, long maxPixels) {
        String best = null;
        String smallest = null;
        for (String candidate : offered) {
            long pixels = pixelsOf(candidate);
            if (pixels <= 0) {
                continue;
            }
            if (smallest == null || pixels < pixelsOf(smallest)) {
                smallest = candidate;
            }
            // The standard entries come first: on a tie they win over a native one.
            if (pixels <= maxPixels && (best == null || pixels > pixelsOf(best))) {
                best = candidate;
            }
        }
        return best != null ? best : smallest != null ? smallest : "1280x720";
    }

    /** The highest offered frame rate up to `limit`, at least 60. */
    static String frameRateUpTo(String[] offered, int limit) {
        int best = 60;
        for (String candidate : offered) {
            try {
                int rate = Integer.parseInt(candidate);
                if (rate <= limit && rate > best) {
                    best = rate;
                }
            } catch (NumberFormatException ignored) {
                // Not a rate this code can compare.
            }
        }
        return Integer.toString(best);
    }

    /** One "key=T:value" line per setting, T being b, i or s. */
    public static String encode(Map<String, Object> values) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            Object value = entry.getValue();
            char type = value instanceof Boolean ? 'b' : value instanceof Integer ? 'i' : 's';
            text.append(entry.getKey()).append('=').append(type).append(':').append(value).append('\n');
        }
        return text.toString();
    }

    /** The settings of KEYS found in `text`; anything else in it is ignored. */
    public static Map<String, Object> decode(String text) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (text == null) {
            return values;
        }
        for (String line : text.split("\n")) {
            int equals = line.indexOf('=');
            if (equals <= 0 || line.length() < equals + 3 || line.charAt(equals + 2) != ':') {
                continue;
            }
            String key = line.substring(0, equals);
            String value = line.substring(equals + 3);
            if (!decides(key)) {
                continue;
            }
            switch (line.charAt(equals + 1)) {
                case 'b':
                    values.put(key, Boolean.parseBoolean(value));
                    break;
                case 'i':
                    try {
                        values.put(key, Integer.parseInt(value));
                    } catch (NumberFormatException ignored) {
                        // A damaged entry leaves that setting as it is.
                    }
                    break;
                case 's':
                    values.put(key, value);
                    break;
                default:
                    break;
            }
        }
        return values;
    }
}
