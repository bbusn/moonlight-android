import com.limelight.preferences.PerformancePresets;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The values of the four preset modes on a few kinds of device, and where they
 * sit on the balance gauge. Run with tools/check_custom_features.py; with the
 * argument "keys" it only prints the settings the presets decide, for the
 * resource check.
 */
public final class PresetChecks {
    private static int checks;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    /** PreferenceConfiguration.getDefaultBitrate, which needs Android to load. */
    private static final PerformancePresets.DefaultBitrate TABLE = (resolution, fpsText) -> {
        String[] size = resolution.split("x");
        int pixels = Integer.parseInt(size[0]) * Integer.parseInt(size[1]);
        int fps = Integer.parseInt(fpsText);
        double frameRateFactor = (fps <= 60 ? fps : (Math.sqrt(fps / 60.f) * 60.f)) / 30.f;
        int[] pixelVals = {640 * 360, 854 * 480, 1280 * 720, 1920 * 1080, 2560 * 1440, 3840 * 2160, -1};
        int[] factorVals = {1, 2, 5, 10, 20, 40, -1};
        float factor;
        for (int i = 0; ; i++) {
            if (pixels == pixelVals[i]) {
                factor = factorVals[i];
                break;
            } else if (pixels < pixelVals[i]) {
                factor = i == 0 ? factorVals[i] :
                        ((float) (pixels - pixelVals[i - 1]) / (pixelVals[i] - pixelVals[i - 1])) * (factorVals[i] - factorVals[i - 1]) + factorVals[i - 1];
                break;
            } else if (pixelVals[i] == -1) {
                factor = factorVals[i - 1];
                break;
            }
        }
        return (int) Math.round(factor * frameRateFactor) * 1000;
    };

    private static final String[] STANDARD = {"640x360", "854x480", "1280x720", "1920x1080", "2560x1440", "3840x2160"};
    private static final String[] RATES = {"30", "60", "90", "120"};

    private static String[] with(String[] base, int keep, String... extra) {
        List<String> all = new ArrayList<>(Arrays.asList(base).subList(0, keep));
        all.addAll(Arrays.asList(extra));
        return all.toArray(new String[0]);
    }

    private static Map<String, Object> values(String mode, PerformancePresets.Device device) {
        return PerformancePresets.values(mode, device, TABLE);
    }

    private static void expect(Map<String, Object> values, String resolution, String fps, int kbps, String what) {
        check(resolution.equals(values.get(PerformancePresets.RESOLUTION)), what + ": resolution " + values.get(PerformancePresets.RESOLUTION));
        check(fps.equals(values.get(PerformancePresets.FPS)), what + ": frame rate " + values.get(PerformancePresets.FPS));
        check(Integer.valueOf(kbps).equals(values.get(PerformancePresets.BITRATE)), what + ": bitrate " + values.get(PerformancePresets.BITRATE));
    }

    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("keys")) {
            for (String key : PerformancePresets.KEYS) System.out.println(key);
            return;
        }

        // A 2560x1600 tablet with an HDR panel: 4K is not offered, the native size is.
        PerformancePresets.Device tablet = new PerformancePresets.Device(
                with(STANDARD, 5, "2560x1600"), RATES, true);
        Map<String, Object> fastest = values(PerformancePresets.MAX_PERFORMANCE, tablet);
        Map<String, Object> performance = values(PerformancePresets.PERFORMANCE, tablet);
        Map<String, Object> quality = values(PerformancePresets.QUALITY, tablet);
        Map<String, Object> max = values(PerformancePresets.MAX_QUALITY, tablet);
        // The host's desktop stays at 1080p in every mode; the highest streams 90 frames a second.
        expect(fastest, "1920x1080", "60", 2000, "tablet maximum performance");
        expect(performance, "1920x1080", "60", 5000, "tablet performance");
        expect(quality, "1920x1080", "60", 10000, "tablet quality");
        expect(max, "1920x1080", "90", 24000, "tablet maximum quality");

        check("3".equals(fastest.get("list_quality_cap")) && "2".equals(performance.get("list_quality_cap"))
                && "1".equals(quality.get("list_quality_cap")) && "0".equals(max.get("list_quality_cap")), "the quality cap eases mode by mode");
        check(Boolean.TRUE.equals(fastest.get("checkbox_adaptive_resolution")) && Boolean.TRUE.equals(performance.get("checkbox_adaptive_resolution"))
                && Boolean.FALSE.equals(quality.get("checkbox_adaptive_resolution")) && Boolean.FALSE.equals(max.get("checkbox_adaptive_resolution")),
                "only the two lower modes may encode fewer pixels");
        check(Boolean.TRUE.equals(fastest.get("checkbox_ultra_low_latency")) && Boolean.FALSE.equals(performance.get("checkbox_ultra_low_latency"))
                && Boolean.FALSE.equals(max.get("checkbox_ultra_low_latency")), "only maximum performance asks the decoder for its low latency options");
        for (Map<String, Object> stable : Arrays.asList(fastest, performance, quality)) {
            check("balanced".equals(stable.get("frame_pacing")) && Boolean.TRUE.equals(stable.get("checkbox_reduce_refresh_rate")),
                    "the lower modes show one frame per refresh of a display slowed to the stream");
            check(Boolean.FALSE.equals(stable.get(PerformancePresets.HDR)) && Boolean.TRUE.equals(stable.get("checkbox_microphone_opus")),
                    "the lower modes leave HDR off and compress the microphone");
        }
        check("smoothness".equals(max.get("frame_pacing")) && Boolean.FALSE.equals(max.get("checkbox_reduce_refresh_rate")), "maximum quality drops no frame");
        check(Boolean.TRUE.equals(max.get(PerformancePresets.HDR)) && Boolean.FALSE.equals(max.get("checkbox_microphone_opus")), "maximum quality uses HDR and an uncompressed microphone");

        for (String mode : PerformancePresets.MODES) {
            if (!PerformancePresets.isPreset(mode)) continue;
            Map<String, Object> preset = values(mode, tablet);
            check(Arrays.asList(PerformancePresets.KEYS).equals(new ArrayList<>(preset.keySet())), mode + " decides every setting, in order");
            for (String key : PerformancePresets.KEYS) {
                check(preset.get(key).getClass() == fastest.get(key).getClass(), mode + " keeps the type of " + key);
            }
            check(Boolean.TRUE.equals(preset.get("checkbox_adaptive_bitrate")) && "auto".equals(preset.get("video_format"))
                    && "auto".equals(preset.get("list_vsync")) && "2".equals(preset.get("list_audio_config")), mode + " keeps the safe choices");
            check(Boolean.FALSE.equals(preset.get("checkbox_async_lfr")) && Boolean.FALSE.equals(preset.get("checkbox_full_range"))
                    && Boolean.FALSE.equals(preset.get("checkbox_unlock_fps")) && Boolean.FALSE.equals(preset.get("checkbox_enable_audiofx")),
                    mode + " leaves the experimental options off");
        }

        // A full HD phone with a taller native size, no HDR.
        PerformancePresets.Device phone = new PerformancePresets.Device(
                with(STANDARD, 4, "2400x1080"), RATES, false);
        expect(values(PerformancePresets.MAX_PERFORMANCE, phone), "1920x1080", "60", 2000, "phone maximum performance");
        expect(values(PerformancePresets.QUALITY, phone), "1920x1080", "60", 10000, "phone quality");
        Map<String, Object> phoneMax = values(PerformancePresets.MAX_QUALITY, phone);
        expect(phoneMax, "1920x1080", "90", 24000, "phone maximum quality: 1080p at 90 whatever the display");
        check(Boolean.FALSE.equals(phoneMax.get(PerformancePresets.HDR)), "no HDR where the device has none");

        // A device that cannot decode 1080p gets the largest size it can.
        PerformancePresets.Device modest = new PerformancePresets.Device(with(STANDARD, 3, "1280x800"), RATES, false);
        check("1280x800".equals(values(PerformancePresets.PERFORMANCE, modest).get(PerformancePresets.RESOLUTION)), "no 1080p offered: the largest size within it");

        // A device with a native size below 1080p offered beside it: every mode still asks for 1080p.
        PerformancePresets.Device small = new PerformancePresets.Device(with(STANDARD, 4, "1280x800"), RATES, false);
        expect(values(PerformancePresets.MAX_QUALITY, small), "1920x1080", "90", 24000, "small display maximum quality");
        expect(values(PerformancePresets.QUALITY, small), "1920x1080", "60", 10000, "small display quality");

        // A 4K television: the highest mode does not follow the display.
        PerformancePresets.Device television = new PerformancePresets.Device(STANDARD, RATES, true);
        expect(values(PerformancePresets.QUALITY, television), "1920x1080", "60", 10000, "television quality");
        expect(values(PerformancePresets.MAX_QUALITY, television), "1920x1080", "90", 24000, "television maximum quality");

        // Faster rates on offer do not raise the highest mode above 90; without 90 it keeps 60.
        PerformancePresets.Device unknown = new PerformancePresets.Device(STANDARD, with(RATES, 4, "144"), false);
        check("90".equals(values(PerformancePresets.MAX_QUALITY, unknown).get(PerformancePresets.FPS)), "144 on offer: still 90");
        PerformancePresets.Device slow = new PerformancePresets.Device(STANDARD, with(RATES, 2), false);
        expect(values(PerformancePresets.MAX_QUALITY, slow), "1920x1080", "60", 20000, "no 90 on offer: 60");

        // The gauge: each preset has its place, whatever the device, and custom settings fall between.
        for (PerformancePresets.Device device : Arrays.asList(tablet, phone, modest, small, television, unknown, slow)) {
            double[] anchors = PerformancePresets.anchors(device, TABLE);
            int[] places = {0, 25, 50, 100};
            int previousKbps = 0;
            for (int i = 0; i < 4; i++) {
                Map<String, Object> preset = values(PerformancePresets.MODES[i], device);
                check(i == 0 || anchors[i] >= anchors[i - 1], "the presets lean more and more towards quality");
                int kbps = (Integer) preset.get(PerformancePresets.BITRATE);
                check(kbps >= previousKbps && kbps >= 500 && kbps <= 150000 && kbps % 500 == 0, "bitrates rise from mode to mode within the slider");
                previousKbps = kbps;
                if (i == 0 || anchors[i] > anchors[i - 1]) {
                    check(PerformancePresets.position(PerformancePresets.score(preset), anchors) == places[i],
                            PerformancePresets.MODES[i] + " sits at " + places[i] + " on the gauge");
                }
            }
        }
        double[] anchors = PerformancePresets.anchors(tablet, TABLE);
        check(PerformancePresets.position(PerformancePresets.score(fastest), anchors) == 0, "maximum performance is at the performance end");
        check(PerformancePresets.position(PerformancePresets.score(quality), anchors) == 50, "quality is in the middle");
        check(PerformancePresets.position(PerformancePresets.score(max), anchors) == 100, "maximum quality is at the quality end");
        Map<String, Object> custom = new LinkedHashMap<>(quality);
        custom.put(PerformancePresets.BITRATE, 30000);
        int raised = PerformancePresets.position(PerformancePresets.score(custom), anchors);
        check(raised > 50 && raised < 100, "more bitrate than quality moves the marker towards the quality end (" + raised + ")");
        custom.put("list_audio_config", "71");
        custom.put("checkbox_full_range", true);
        check(PerformancePresets.position(PerformancePresets.score(custom), anchors) > raised, "so do surround sound and full range");
        custom = new LinkedHashMap<>(performance);
        custom.put("checkbox_async_lfr", true);
        custom.put("frame_pacing", "latency");
        int lowered = PerformancePresets.position(PerformancePresets.score(custom), anchors);
        check(lowered < 25 && lowered >= 0, "latency options move it towards the performance end (" + lowered + ")");
        check(PerformancePresets.position(PerformancePresets.score(new LinkedHashMap<>()), anchors) >= 0, "settings never stored take the defaults");

        // What a preset replaced comes back as it was.
        Map<String, Object> decoded = PerformancePresets.decode(PerformancePresets.encode(max));
        check(decoded.equals(max) && new ArrayList<>(decoded.keySet()).equals(new ArrayList<>(max.keySet())), "saved custom values survive the round trip");
        Map<String, Object> damaged = PerformancePresets.decode("list_fps=s:90\nunknown=s:1\nseekbar_bitrate_kbps=i:abc\ncheckbox_enable_hdr=b:true\nnonsense\n=\nlist_vsync=x:1\n");
        check(damaged.size() == 2 && "90".equals(damaged.get("list_fps")) && Boolean.TRUE.equals(damaged.get("checkbox_enable_hdr")), "damaged or foreign entries are ignored");
        check(PerformancePresets.decode(null).isEmpty() && PerformancePresets.decode("").isEmpty(), "nothing saved, nothing restored");

        check(PerformancePresets.CUSTOM.equals(PerformancePresets.normalise(null)) && PerformancePresets.CUSTOM.equals(PerformancePresets.normalise("old")),
                "an unknown mode is the custom one");
        check(PerformancePresets.MAX_PERFORMANCE.equals(PerformancePresets.normalise("turbo")), "the mode version 323 called turbo is maximum performance");
        check(!PerformancePresets.isPreset(null) && !PerformancePresets.isPreset("custom") && PerformancePresets.isPreset("turbo"), "which modes lock the settings");
        check(PerformancePresets.MODES.length == 5 && PerformancePresets.CUSTOM.equals(PerformancePresets.MODES[4]), "five modes, the free one last");
        boolean refused = false;
        try {
            values(PerformancePresets.CUSTOM, tablet);
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        check(refused, "the custom mode has no values of its own");

        System.out.println("Passed " + checks + " preset checks.");
    }
}
