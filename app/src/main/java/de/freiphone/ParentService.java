package de.freiphone;

import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.os.*;
import java.io.*;
import java.net.*;

public class ParentService extends BaseService {
    static volatile String status = "";
    static volatile boolean active;
    static volatile int level;              // 0..100
    static volatile int threshold = 15;
    static volatile boolean listenAlways;
    static volatile boolean wantMic = true;   // Fernsteuerung Babygeraet

    private volatile Socket socket;
    private volatile long lastGood;
    private volatile String problem = "";

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (running || i == null) return START_NOT_STICKY;
        foreground("Elterngerät: Überwachung läuft", ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        lock();
        running = active = true;
        wantMic = true;
        level = 0;
        lastGood = SystemClock.elapsedRealtime();
        status = "Verbinde …";
        String host = i.getStringExtra("host"), code = i.getStringExtra("code");
        new Thread(() -> receive(host, code)).start();
        new Thread(this::watchdog).start();
        return START_NOT_STICKY;
    }

    private void receive(String host, String code) {
        int min = AudioTrack.getMinBufferSize(Protocol.RATE,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(Protocol.RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(min, Protocol.PCM_BYTES * 4))
                .build();
        track.play();
        byte[] silence = new byte[Protocol.PCM_BYTES];
        while (running) {
            try (Socket s = new Socket()) {
                socket = s;
                s.connect(new InetSocketAddress(host, Protocol.PORT), 4000);
                s.setSoTimeout(5000);
                DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
                DataOutputStream out = new DataOutputStream(s.getOutputStream());
                Protocol p = Protocol.client(code, in, out);
                new Thread(() -> control(s, p, out)).start();
                long loudUntil = 0, lastSignal = SystemClock.elapsedRealtime();
                while (running) {
                    byte[] f = p.read(in, Protocol.FRAME);
                    long now = SystemClock.elapsedRealtime();
                    String akku = "\nAkku Babygerät: " + (f[0] & 0xff) + " %"
                            + ((f[0] & 0xff) <= 20 ? " – bitte laden!" : "");
                    if (f[1] == 0) {                    // Babygeraet meldet Pause
                        level = 0;
                        lastSignal = now;
                        if (wantMic) problem = "Mikrofon am Babygerät startet nicht";
                        else { problem = ""; lastGood = now; }
                        status = (wantMic ? "Starte Mikrofon …" : "Pausiert – es wird NICHT überwacht") + akku;
                        continue;
                    }
                    double sum = 0;
                    for (int k = Protocol.HEADER; k + 1 < f.length; k += 2) {
                        short v = (short) ((f[k] & 0xff) | (f[k + 1] << 8));
                        sum += (double) v * v;
                    }
                    double rms = Math.sqrt(sum / (Protocol.PCM_BYTES / 2));
                    // -60 dB .. 0 dB auf 0 .. 100
                    level = (int) Math.max(0, Math.min(100,
                            (20 * Math.log10(Math.max(rms, 1) / 32768) + 60) * 100 / 60));
                    // Exakte Null ueber laengere Zeit = Mikrofon vom System stummgeschaltet
                    if (sum > 0) lastSignal = now;
                    if (now - lastSignal > 10000) {
                        problem = "Mikrofon am Babygerät ist stumm";
                    } else {
                        problem = "";
                        lastGood = now;
                    }
                    if (level >= threshold) loudUntil = now + 4000;
                    boolean audible = listenAlways || now < loudUntil;
                    if (audible) track.write(f, Protocol.HEADER, Protocol.PCM_BYTES);
                    else track.write(silence, 0, silence.length);
                    status = (now < loudUntil ? "Geräusch!" : "Verbunden, ruhig") + akku;
                }
            } catch (Exception e) {
                if (!running) break;
                level = 0;
                problem = "Keine Verbindung (" + e.getMessage() + ")";
                status = problem;
                SystemClock.sleep(2000);
            }
        }
        track.release();
    }

    /** Schickt den gewuenschten Mikrofonzustand, zugleich Lebenszeichen. */
    private void control(Socket s, Protocol p, DataOutputStream out) {
        try {
            while (running && !s.isClosed()) {
                p.write(out, new byte[]{(byte) (wantMic ? 1 : 0)});
                SystemClock.sleep(1000);
            }
        } catch (Exception ignored) {}      // receive() verbindet neu
    }

    /** Alarm, wenn laenger als 10 s kein brauchbarer Ton ankommt. */
    private void watchdog() {
        ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
        Vibrator vib = getSystemService(Vibrator.class);
        while (running) {
            if (SystemClock.elapsedRealtime() - lastGood > 10000) {
                status = "ALARM: " + (problem.isEmpty() ? "Keine Daten" : problem);
                tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1000);
                vib.vibrate(VibrationEffect.createOneShot(800, VibrationEffect.DEFAULT_AMPLITUDE));
            }
            SystemClock.sleep(2000);
        }
        tone.release();
    }

    @Override public void onDestroy() {
        running = active = false;
        try { if (socket != null) socket.close(); } catch (IOException ignored) {}
        super.onDestroy();
    }
}
