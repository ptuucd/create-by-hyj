package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight, zero-asset procedural sound-effects & tactile haptics engine for HYJ Quiz App:
 * - Synthesizes warm harmonic electric chimes (quiz correct, 3/5/10+ combo tiers, wrong,
 *   gacha SR/SSR fanfares, level-up, badge unlock, pet pat) on a single background thread
 * - Automatically respects Android Silent / Vibrate ringer modes (never disrupts classrooms!)
 * - Strict API 24-35 safety: isolates API 26 VibrationEffect inside Api26VibratorHelper
 */
public final class SoundFxManager {

    private static final String PREFS_UI = "hyj_app_ui_prefs";
    public static final String KEY_SOUND_FX_ENABLED = "sound_fx_enabled";
    public static final String KEY_HAPTICS_ENABLED = "haptics_fx_enabled";

    static final int SAMPLE_RATE = 44100;

    private static final ExecutorService AUDIO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "hyj-sound-fx");
        t.setDaemon(true);
        return t;
    });

    // Note sequence rows: { freqHz, durationMs, volume(0..1), harmonicRichness(0..1) }
    private static final double[][] NOTES_CORRECT_NORMAL = {
            {659.25, 70, 0.68, 0.25},  // E5
            {987.77, 120, 0.74, 0.30}  // B5
    };

    private static final double[][] NOTES_COMBO_3 = {
            {523.25, 55, 0.68, 0.30},  // C5
            {659.25, 55, 0.72, 0.32},  // E5
            {783.99, 58, 0.76, 0.35},  // G5
            {1046.50, 130, 0.82, 0.38} // C6
    };

    private static final double[][] NOTES_COMBO_5 = {
            {659.25, 50, 0.70, 0.35},  // E5
            {830.61, 50, 0.74, 0.38},  // G#5
            {987.77, 55, 0.78, 0.42},  // B5
            {1318.51, 150, 0.84, 0.45} // E6
    };

    private static final double[][] NOTES_COMBO_10 = {
            {523.25, 48, 0.72, 0.40},  // C5
            {659.25, 48, 0.76, 0.42},  // E5
            {783.99, 48, 0.80, 0.44},  // G5
            {987.77, 52, 0.82, 0.46},  // B5
            {1046.50, 65, 0.85, 0.48}, // C6
            {1567.98, 185, 0.88, 0.50} // G6 radiant peak
    };

    private static final double[][] NOTES_WRONG = {
            {261.63, 82, 0.62, 0.18},  // C4
            {207.65, 125, 0.58, 0.15}  // G#3 soft muted drop
    };

    private static final double[][] NOTES_GACHA_COMMON = {
            {587.33, 72, 0.66, 0.22},  // D5
            {440.00, 110, 0.62, 0.18}  // A4
    };

    private static final double[][] NOTES_GACHA_SR = {
            {698.46, 60, 0.70, 0.32},  // F5
            {880.00, 60, 0.74, 0.36},  // A5
            {1046.50, 68, 0.78, 0.40}, // C6
            {1396.91, 165, 0.84, 0.42} // F6
    };

    private static final double[][] NOTES_GACHA_SSR = {
            {523.25, 58, 0.72, 0.38},  // C5
            {783.99, 58, 0.76, 0.42},  // G5
            {1046.50, 64, 0.80, 0.46}, // C6
            {1318.51, 72, 0.84, 0.48}, // E6
            {1567.98, 230, 0.88, 0.52} // G6 heroic shimmer
    };

    private static final double[][] NOTES_LEVEL_UP = {
            {587.33, 58, 0.70, 0.34},  // D5
            {739.99, 58, 0.74, 0.36},  // F#5
            {880.00, 60, 0.78, 0.38},  // A5
            {1174.66, 72, 0.82, 0.42}, // D6
            {1479.98, 195, 0.86, 0.45} // F#6
    };

    private static final double[][] NOTES_PET_PAT = {
            {880.00, 42, 0.58, 0.20},  // A5
            {1174.66, 60, 0.62, 0.22}  // D6 playful chirp
    };

    private SoundFxManager() {
    }

    public static boolean isSoundEnabled(Context ctx) {
        if (ctx == null) return false;
        try {
            return ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .getBoolean(KEY_SOUND_FX_ENABLED, true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static void setSoundEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return;
        try {
            ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_SOUND_FX_ENABLED, enabled)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    public static boolean isHapticsEnabled(Context ctx) {
        if (ctx == null) return false;
        try {
            return ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .getBoolean(KEY_HAPTICS_ENABLED, true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static void setHapticsEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return;
        try {
            ctx.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_HAPTICS_ENABLED, enabled)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    public static void playQuizCorrect(Context ctx, int combo) {
        if (ctx == null) return;
        if (combo >= 10) {
            playAsync(ctx, NOTES_COMBO_10);
            vibratePattern(ctx, new long[]{0, 26, 36, 32, 36, 52}, new int[]{0, 175, 0, 210, 0, 245});
        } else if (combo >= 5) {
            playAsync(ctx, NOTES_COMBO_5);
            vibratePattern(ctx, new long[]{0, 22, 34, 38}, new int[]{0, 155, 0, 215});
        } else if (combo >= 3) {
            playAsync(ctx, NOTES_COMBO_3);
            vibratePattern(ctx, new long[]{0, 18, 30, 26}, new int[]{0, 130, 0, 180});
        } else {
            playAsync(ctx, NOTES_CORRECT_NORMAL);
            vibrateOneShot(ctx, 16L, 110);
        }
    }

    public static void playQuizWrong(Context ctx) {
        if (ctx == null) return;
        playAsync(ctx, NOTES_WRONG);
        vibratePattern(ctx, new long[]{0, 28, 42, 24}, new int[]{0, 120, 0, 90});
    }

    /**
     * tier: 0 = miss/dup gentle chime, 1 = SR sparkle, 2 = SSR / Christmas Limited fanfare.
     */
    public static void playGachaOpen(Context ctx, int tier) {
        if (ctx == null) return;
        if (tier >= 2) {
            playAsync(ctx, NOTES_GACHA_SSR);
            vibratePattern(ctx, new long[]{0, 24, 32, 28, 32, 60}, new int[]{0, 170, 0, 210, 0, 255});
        } else if (tier == 1) {
            playAsync(ctx, NOTES_GACHA_SR);
            vibratePattern(ctx, new long[]{0, 20, 32, 36}, new int[]{0, 145, 0, 195});
        } else {
            playAsync(ctx, NOTES_GACHA_COMMON);
            vibrateOneShot(ctx, 18L, 100);
        }
    }

    public static void playLevelUp(Context ctx) {
        if (ctx == null) return;
        playAsync(ctx, NOTES_LEVEL_UP);
        vibratePattern(ctx, new long[]{0, 24, 34, 28, 34, 54}, new int[]{0, 165, 0, 205, 0, 240});
    }

    public static void playPetPat(Context ctx) {
        if (ctx == null) return;
        playAsync(ctx, NOTES_PET_PAT);
        vibrateOneShot(ctx, 12L, 85);
    }

    private static boolean shouldAudiblyPlay(Context ctx) {
        if (!isSoundEnabled(ctx)) return false;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getStreamVolume(AudioManager.STREAM_MUSIC) <= 0) {
                // Follow phone Media Volume (STREAM_MUSIC) directly; never blocked by Notification/Ringer silent mode!
                return false;
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    private static final java.util.concurrent.atomic.AtomicLong latestPlaySeq =
            new java.util.concurrent.atomic.AtomicLong(0L);

    private static void playAsync(Context ctx, final double[][] notes) {
        if (!shouldAudiblyPlay(ctx)) return;
        final long mySeq = latestPlaySeq.incrementAndGet();
        try {
            AUDIO_EXECUTOR.execute(() -> {
                if (latestPlaySeq.get() != mySeq) return; // drop stale queued sounds on rapid taps!
                playPcmBlocking(synthesizeToneSequence(notes), mySeq);
            });
        } catch (Throwable ignored) {
        }
    }

    /**
     * Pure-JVM testable PCM16 harmonic tone synthesizer with smooth ADSR envelope.
     */
    static short[] synthesizeToneSequence(double[][] notes) {
        if (notes == null || notes.length == 0) return new short[0];
        int totalSamples = 0;
        int[] noteLens = new int[notes.length];
        for (int i = 0; i < notes.length; i++) {
            int n = Math.max(1, (int) Math.round(SAMPLE_RATE * (notes[i][1] / 1000.0)));
            noteLens[i] = n;
            totalSamples += n;
        }
        // Append 35ms silence tail so OEM Audio HAL finishes flushing cleanly without truncating the last note
        int tailSamples = (int) Math.round(SAMPLE_RATE * 0.035);
        short[] pcm = new short[totalSamples + tailSamples];
        int offset = 0;
        for (int idx = 0; idx < notes.length; idx++) {
            double freq = Math.max(40.0, notes[idx][0]);
            double vol = Math.max(0.0, Math.min(1.0, notes[idx][2]));
            double harm = Math.max(0.0, Math.min(1.0, notes[idx][3]));
            int len = noteLens[idx];
            int attack = Math.max(1, Math.min(len / 6, (int) (SAMPLE_RATE * 0.008)));
            int release = Math.max(1, Math.min(len / 2, (int) (SAMPLE_RATE * 0.032)));

            for (int i = 0; i < len; i++) {
                double t = i / (double) SAMPLE_RATE;
                double env;
                if (i < attack) {
                    env = i / (double) attack;
                } else {
                    // Continuous gentle acoustic decay smoothly scaled by release ramp (zero click discontinuity)
                    double sustainFrac = (i - attack) / (double) Math.max(1, len - attack);
                    env = 1.0 - 0.30 * sustainFrac;
                    if (i > len - release) {
                        env *= Math.max(0.0, (len - i) / (double) release);
                    }
                }
                // Warm fundamental sine + gentle 2nd & 3rd bell harmonics
                double wave = Math.sin(2.0 * Math.PI * freq * t) * (1.0 - 0.25 * harm)
                        + Math.sin(2.0 * Math.PI * freq * 2.0 * t) * (0.20 * harm)
                        + Math.sin(2.0 * Math.PI * freq * 3.0 * t) * (0.07 * harm);
                double sample = wave * env * vol * 28000.0;
                int clamped = (int) Math.max(-32767.0, Math.min(32767.0, Math.round(sample)));
                pcm[offset + i] = (short) clamped;
            }
            offset += len;
        }
        return pcm;
    }

    private static void playPcmBlocking(short[] pcm, long seq) {
        if (pcm == null || pcm.length == 0) return;
        AudioTrack track = null;
        try {
            int minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufBytes = Math.max(minBuf > 0 ? minBuf * 2 : 8192, 8192);
            if ((bufBytes & 1) != 0) bufBytes++;

            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
            track = new AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(bufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                return;
            }
            track.setVolume(AudioTrack.getMaxVolume());
            track.play();

            int minSamples = bufBytes / 2;
            short[] streamBuf = (pcm.length < minSamples)
                    ? java.util.Arrays.copyOf(pcm, minSamples) : pcm;

            int offset = 0;
            int chunkSize = 2048;
            while (offset < streamBuf.length && latestPlaySeq.get() == seq) {
                int toWrite = Math.min(chunkSize, streamBuf.length - offset);
                int w = track.write(streamBuf, offset, toWrite, AudioTrack.WRITE_BLOCKING);
                if (w <= 0) break;
                offset += w;
            }

            if (latestPlaySeq.get() == seq) {
                long nominalMs = Math.max(80L, (pcm.length * 1000L) / SAMPLE_RATE);
                long drainDeadline = System.currentTimeMillis() + nominalMs + 240L;
                while (System.currentTimeMillis() < drainDeadline && latestPlaySeq.get() == seq) {
                    try {
                        if (track.getPlaybackHeadPosition() >= pcm.length) {
                            break;
                        }
                        Thread.sleep(15L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    } catch (Throwable ignored) {
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (track != null) {
                try {
                    track.stop();
                } catch (Throwable ignored) {
                }
                try {
                    track.release();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    static boolean shouldVibrate(Context ctx) {
        if (!isHapticsEnabled(ctx)) return false;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() == AudioManager.RINGER_MODE_SILENT) {
                return false;
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private static void vibrateOneShot(Context ctx, long ms, int amplitude) {
        if (!shouldVibrate(ctx)) return;
        try {
            Vibrator vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (vib == null || !vib.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) {
                Api26VibratorHelper.vibrateOneShot(vib, ms, amplitude);
            } else {
                vib.vibrate(ms);
            }
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private static void vibratePattern(Context ctx, long[] timings, int[] amplitudes) {
        if (!shouldVibrate(ctx)) return;
        try {
            Vibrator vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (vib == null || !vib.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26) {
                Api26VibratorHelper.vibrateWaveform(vib, timings, amplitudes);
            } else {
                vib.vibrate(timings, -1);
            }
        } catch (Throwable ignored) {
        }
    }

    private static final class Api26VibratorHelper {
        static void vibrateOneShot(Vibrator vib, long ms, int amplitude) {
            int amp = Math.max(1, Math.min(255, amplitude));
            vib.vibrate(VibrationEffect.createOneShot(ms, amp));
        }

        static void vibrateWaveform(Vibrator vib, long[] timings, int[] amplitudes) {
            vib.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1));
        }
    }
}
