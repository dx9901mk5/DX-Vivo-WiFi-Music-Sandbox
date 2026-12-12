package top.niunaijun.blackbox.utils;

import android.content.Context;
import android.content.Intent;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;

public class AudioStreamTracker {
    public static final String ACTION_AUDIO_STREAM_UPDATE = "com.xs.fm.lite.ACTION_AUDIO_STREAM_UPDATE";

    public static void recordStream(int sampleRate, int bitDepth, int channels, String engine) {
        try {
            if (sampleRate <= 0) return;
            if (bitDepth <= 0) bitDepth = 16;
            if (channels <= 0) channels = 2;
            int bitrateKbps = (int) (((long) sampleRate * bitDepth * channels) / 1000L);

            String appPkg = "";
            try {
                appPkg = BActivityThread.getAppPackageName();
            } catch (Throwable ignored) {}
            if (appPkg == null) appPkg = "";

            Context ctx = BlackBoxCore.getContext();
            if (ctx != null) {
                Intent intent = new Intent(ACTION_AUDIO_STREAM_UPDATE);
                intent.setPackage(BlackBoxCore.getHostPkg());
                intent.putExtra("app_pkg", appPkg);
                intent.putExtra("sample_rate", sampleRate);
                intent.putExtra("bit_depth", bitDepth);
                intent.putExtra("channels", channels);
                intent.putExtra("bitrate_kbps", bitrateKbps);
                intent.putExtra("engine", engine != null ? engine : "AudioTrack");
                intent.putExtra("timestamp", System.currentTimeMillis());
                ctx.sendBroadcast(intent);
            }
        } catch (Throwable t) {
            Slog.w("AudioStreamTracker", "recordStream error: " + t.getMessage());
        }
    }
}
