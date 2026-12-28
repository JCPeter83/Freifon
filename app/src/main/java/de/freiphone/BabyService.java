package de.freiphone;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.net.nsd.*;
import android.os.BatteryManager;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class BabyService extends BaseService {
    static volatile String status = "";
    static volatile boolean active;

    private final Set<BlockingQueue<byte[]>> clients = ConcurrentHashMap.newKeySet();
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final Set<Socket> listening = ConcurrentHashMap.newKeySet();   // wollen Ton
    private ServerSocket server;
    private NsdManager nsd;
    private NsdManager.RegistrationListener registration;

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (running || i == null) return START_NOT_STICKY;
        foreground("Babygerät: bereit zur Fernsteuerung", ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        lock();
        running = active = true;
        status = "Bereit, warte auf Elterngerät …";
        String code = i.getStringExtra("code");
        new Thread(this::record).start();
        new Thread(() -> serve(code)).start();
        announce();
        return START_NOT_STICKY;
    }

    /** Mikrofon laeuft nur, solange ein Elterngeraet zuhoeren will. */
    @SuppressLint("MissingPermission")
    private void record() {
        AudioRecord rec = null;
        BatteryManager bm = getSystemService(BatteryManager.class);
        while (running) {
            try {
                byte[] frame = new byte[Protocol.FRAME];
                if (listening.isEmpty()) {
                    if (rec != null) { rec.release(); rec = null; }
                    SystemClock.sleep(500);             // Lebenszeichen ohne Ton
                } else {
                    if (rec == null) {
                        int min = AudioRecord.getMinBufferSize(Protocol.RATE,
                                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                        rec = new AudioRecord(MediaRecorder.AudioSource.MIC, Protocol.RATE,
                                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                                Math.max(min, Protocol.PCM_BYTES * 4));
                        rec.startRecording();
                    }
                    int off = Protocol.HEADER;
                    while (off < frame.length && running) {
                        int n = rec.read(frame, off, frame.length - off);
                        if (n <= 0) throw new IOException("Mikrofonfehler " + n);
                        off += n;
                    }
                    frame[1] = 1;
                }
                frame[0] = (byte) bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                for (BlockingQueue<byte[]> q : clients) {
                    if (!q.offer(frame)) { q.poll(); q.offer(frame); }
                }
                status = clients.isEmpty() ? "Bereit, warte auf Elterngerät …"
                        : "Verbunden: " + clients.size() + " Elterngerät(e)\nMikrofon "
                        + (listening.isEmpty() ? "pausiert" : "an");
            } catch (Exception e) {
                status = "Fehler: " + e.getMessage();   // Elterngeraet schlaegt dann Alarm
                if (rec != null) { rec.release(); rec = null; }
                SystemClock.sleep(2000);
            }
        }
        if (rec != null) rec.release();
    }

    private void serve(String code) {
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(Protocol.PORT));
            while (running) {
                Socket s = server.accept();
                try {
                    if (clients.size() >= 4) { s.close(); continue; }
                    s.setSoTimeout(4000);
                    DataInputStream in = new DataInputStream(s.getInputStream());
                    DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
                    Protocol p = Protocol.server(code, in, out);
                    s.setSoTimeout(10000);      // Elterngeraet meldet sich jede Sekunde
                    sockets.add(s);
                    new Thread(() -> send(s, p, out)).start();
                    new Thread(() -> commands(s, p, in)).start();
                } catch (Exception e) {
                    s.close();
                    Thread.sleep(2000);     // bremst das Durchprobieren von Codes
                }
            }
        } catch (Exception e) {
            if (running) status = "Netzwerkfehler: " + e.getMessage();
        }
    }

    private void send(Socket s, Protocol p, DataOutputStream out) {
        BlockingQueue<byte[]> q = new ArrayBlockingQueue<>(30);
        clients.add(q);
        try {
            while (running && !s.isClosed()) {
                byte[] f = q.poll(1, TimeUnit.SECONDS);
                if (f != null) p.write(out, f);
            }
        } catch (Exception ignored) {
        } finally {
            clients.remove(q);
            sockets.remove(s);
            listening.remove(s);
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    /** Befehle vom Elterngeraet: 1 = Mikrofon an, 0 = Pause. */
    private void commands(Socket s, Protocol p, DataInputStream in) {
        try {
            while (running) {
                if (p.read(in, 1)[0] == 1) listening.add(s);
                else listening.remove(s);
            }
        } catch (Exception ignored) {
        } finally {
            listening.remove(s);
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    private void announce() {
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName("Freiphone");
        info.setServiceType(Protocol.SERVICE);
        info.setPort(Protocol.PORT);
        registration = new NsdManager.RegistrationListener() {
            public void onServiceRegistered(NsdServiceInfo s) {}
            public void onRegistrationFailed(NsdServiceInfo s, int e) {}
            public void onServiceUnregistered(NsdServiceInfo s) {}
            public void onUnregistrationFailed(NsdServiceInfo s, int e) {}
        };
        nsd = getSystemService(NsdManager.class);
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration);
    }

    @Override public void onDestroy() {
        running = active = false;
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        for (Socket s : sockets) try { s.close(); } catch (IOException ignored) {}
        if (registration != null) nsd.unregisterService(registration);
        super.onDestroy();
    }
}
