package com.naivety.zhicolor.home;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.os.Looper;
import android.os.Process;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Short-lived root entry point. Captures MEDIA/UNKNOWN playback from ONE UID; never a microphone.
 * No capture-policy override, output-mix fallback, recording file, or persistent service.
 * Only 48 spectrum amplitudes and two level measurements leave this process. */
public final class PlaybackCaptureProcess {
    public static final int MAGIC = 0x5a484950;
    public static final int MAGIC_V2 = 0x5a484951;
    public static final int MAGIC_V3 = 0x5a484952;
    private static final int RATE = 48000;
    // Matches iOS 27 MPCProcessAudioTap (audioAnalysisRefreshRate = 30 -> exp2(ceil(log2(48000/30))) = 2048).
    private static final int FRAMES = 2048;
    // Drain r_submix continuously in small chunks so FFT/IPC work never stalls DuplicatingThread.
    private static final int READ_CHUNK_FRAMES = 512;
    public static void main(String[] args) {
        int exit = 0;
        try { run(Integer.parseInt(args[0]), Integer.parseInt(args[1])); }
        catch (Throwable error) { System.err.println("ZHIColor playback capture: " + error); exit = 1; }
        System.exit(exit);
    }

    private static void run(int uid, int ownerPid) throws Exception {
        if (uid < 10000 || ownerPid <= 0) throw new IllegalArgumentException("Invalid playback owner");
        Looper.prepare();
        Object thread = Class.forName("android.app.ActivityThread").getMethod("systemMain").invoke(null);
        Context context = (Context) thread.getClass().getMethod("getSystemContext").invoke(thread);
        AudioManager manager = context.getSystemService(AudioManager.class);
        Class<?> ruleClass = Class.forName("android.media.audiopolicy.AudioMixingRule");
        Class<?> rbClass = Class.forName("android.media.audiopolicy.AudioMixingRule$Builder");
        Class<?> mixClass = Class.forName("android.media.audiopolicy.AudioMix");
        Class<?> mbClass = Class.forName("android.media.audiopolicy.AudioMix$Builder");
        Class<?> policyClass = Class.forName("android.media.audiopolicy.AudioPolicy");
        Class<?> pbClass = Class.forName("android.media.audiopolicy.AudioPolicy$Builder");
        Object rb = rbClass.getConstructor().newInstance();
        rbClass.getMethod("addMixRule", int.class, Object.class).invoke(rb, 4, uid);
        for (int usage : new int[] {AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_UNKNOWN}) {
            rbClass.getMethod("addRule", AudioAttributes.class, int.class).invoke(rb,
                new AudioAttributes.Builder().setUsage(usage).build(), 1);
        }
        Object rule = rbClass.getMethod("build").invoke(rb);
        Object mb = mbClass.getConstructor(ruleClass).newInstance(rule);
        AudioFormat format = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
        mbClass.getMethod("setFormat", AudioFormat.class).invoke(mb, format);
        // LOOP_BACK | RENDER duplicates matching playback and leaves the user's output audible.
        mbClass.getMethod("setRouteFlags", int.class).invoke(mb, 3);
        Object mix = mbClass.getMethod("build").invoke(mb);
        Object pb = pbClass.getConstructor(Context.class).newInstance(context);
        pbClass.getMethod("setLooper", Looper.class).invoke(pb, Looper.myLooper());
        pbClass.getMethod("addMix", mixClass).invoke(pb, mix);
        Object policy = pbClass.getMethod("build").invoke(pb);
        int status = (Integer) AudioManager.class.getMethod("registerAudioPolicy", policyClass).invoke(manager, policy);
        if (status != 0) throw new IllegalStateException("Audio policy registration: " + status);
        AudioRecord record = null;
        AtomicBoolean running = new AtomicBoolean(true);
        try {
            record = (AudioRecord) policyClass.getMethod("createAudioRecordSink", mixClass).invoke(policy, mix);
            if (record == null || record.getState() != AudioRecord.STATE_INITIALIZED)
                throw new IllegalStateException("Playback sink initialization");
            final AudioRecord sink = record;
            Thread endOfOwner = new Thread(() -> {
                try { System.in.read(); } catch (Exception ignored) {}
                running.set(false);
                try { sink.stop(); } catch (Exception ignored) {}
            }, "ZHIColor-capture-owner");
            endOfOwner.setDaemon(true); endOfOwner.start();
            record.startRecording();
            final DataOutputStream output = new DataOutputStream(new BufferedOutputStream(System.out));
            output.writeInt(MAGIC_V3); output.flush();
            final Object handoffLock = new Object();
            final short[] latestSnapshot = new short[FRAMES * 2];
            final long[] latestCapturedAtNanos = new long[1];
            final boolean[] snapshotReady = new boolean[1];
            final File owner = new File("/proc/" + ownerPid);
            Thread analyzer = new Thread(() -> {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                short[] work = new short[FRAMES * 2];
                float[] left = new float[FRAMES], right = new float[FRAMES];
                WaveformSpectrum fftLeft = new WaveformSpectrum(), fftRight = new WaveformSpectrum();
                RawBackgroundSpectrum backgroundSpectrum = new RawBackgroundSpectrum();
                int cachedOutputLatencyMs = queryOutputLatencyMs(manager);
                int latencyRefreshCounter = 0;
                try {
                    while (running.get()) {
                        long capturedAtNanos;
                        synchronized (handoffLock) {
                            while (running.get() && !snapshotReady[0]) {
                                handoffLock.wait();
                            }
                            if (!running.get()) break;
                            System.arraycopy(latestSnapshot, 0, work, 0, work.length);
                            capturedAtNanos = latestCapturedAtNanos[0];
                            snapshotReady[0] = false;
                        }
                        if (++latencyRefreshCounter >= 24) {
                            latencyRefreshCounter = 0;
                            cachedOutputLatencyMs = queryOutputLatencyMs(manager);
                        }
                        float peak = 0f;
                        for (int i = 0; i < FRAMES; i++) {
                            left[i] = work[2 * i] / 32768f;
                            right[i] = work[2 * i + 1] / 32768f;
                            peak = Math.max(peak, Math.max(Math.abs(left[i]), Math.abs(right[i])));
                        }
                        WaveformSpectrum.Frame l = fftLeft.analyze(left, RATE * 1000);
                        WaveformSpectrum.Frame r = fftRight.analyze(right, RATE * 1000);
                        List<Float> lb = l.getBands(), rbands = r.getBands();
                        for (int i = 0; i < 48; i++) output.writeFloat(powerMean(lb.get(i), rbands.get(i)));
                        output.writeFloat(powerMean(l.getRms(), r.getRms())); output.writeFloat(peak);
                        BackgroundAudioFrame background = backgroundSpectrum.analyzeStereo(left, right, RATE * 1000);
                        output.writeFloat(background.getLow()); output.writeFloat(background.getMid()); output.writeFloat(background.getHigh());
                        output.writeFloat(background.getLevel());
                        output.writeLong(capturedAtNanos);
                        output.writeInt(cachedOutputLatencyMs);
                        output.flush();
                    }
                } catch (InterruptedException ignored) {
                } catch (Throwable error) {
                    if (running.get()) System.err.println("ZHIColor playback capture write: " + error);
                } finally {
                    running.set(false);
                    try { sink.stop(); } catch (Exception ignored) {}
                }
            }, "ZHIColor-capture-analyze");
            analyzer.setDaemon(true);
            analyzer.start();
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
                short[] chunk = new short[READ_CHUNK_FRAMES * 2];
                short[] accum = new short[FRAMES * 2];
                int accumPos = 0;
                while (running.get()) {
                    int read = record.read(chunk, 0, chunk.length);
                    if (read <= 0) {
                        running.set(false);
                        break;
                    }
                    int pos = 0;
                    while (pos < read && running.get()) {
                        int take = Math.min(accum.length - accumPos, read - pos);
                        System.arraycopy(chunk, pos, accum, accumPos, take);
                        accumPos += take;
                        pos += take;
                        if (accumPos == accum.length) {
                            if (!owner.exists()) {
                                running.set(false);
                                break;
                            }
                            long capturedAtNanos = android.os.SystemClock.elapsedRealtimeNanos();
                            synchronized (handoffLock) {
                                System.arraycopy(accum, 0, latestSnapshot, 0, accum.length);
                                latestCapturedAtNanos[0] = capturedAtNanos;
                                snapshotReady[0] = true;
                                handoffLock.notify();
                            }
                            accumPos = 0;
                        }
                    }
                }
            } finally {
                running.set(false);
                synchronized (handoffLock) {
                    handoffLock.notifyAll();
                }
                try { sink.stop(); } catch (Exception ignored) {}
                try { analyzer.join(500L); } catch (InterruptedException ignored) {}
            }
        } finally {
            running.set(false);
            if (record != null) {
                try { record.stop(); } catch (Exception ignored) {}
                record.release();
            }
            AudioManager.class.getMethod("unregisterAudioPolicy", policyClass).invoke(manager, policy);
        }
    }
    private static int queryOutputLatencyMs(AudioManager manager) {
        if (manager == null) return 0;
        try {
            Object value = AudioManager.class
                .getMethod("getOutputLatency", int.class)
                .invoke(manager, AudioManager.STREAM_MUSIC);
            if (value instanceof Integer) {
                int ms = (Integer) value;
                return (ms > 0 && ms <= 2000) ? ms : 0;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static float powerMean(float a, float b) { return (float) Math.sqrt((a * a + b * b) * 0.5f); }
}
