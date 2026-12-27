package de.freiphone;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.net.nsd.*;
import android.os.BatteryManager;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class BabyService extends BaseService {
    static volatile String status = "";
    static volatile boolean active;

    private final Set<BlockingQueue<byte[]>> clients = ConcurrentHashMap.newKeySet();
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private ServerSocket server;
    private NsdManager nsd;
    private NsdManager.RegistrationListener registration;

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (running || i == null) return START_NOT_STICKY;
        foreground("Babygerät: Mikrofon ist aktiv", ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        lock();
        running = active = true;
        status = "Warte auf Elterngerät …";
        String code = i.getStringExtra("code");
        new Thread(this::record).start();
        new Thread(() -> serve(code)).start();
        announce();
        return START_NOT_STICKY;
    }

    @SuppressLint("MissingPermission")
    private void record() {
        AudioRecord rec = null;
        try {
            int min = AudioRecord.getMinBufferSize(Protocol.RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(MediaRecorder.AudioSource.MIC, Protocol.RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min, Protocol.PCM_BYTES * 4));
            rec.startRecording();
            BatteryManager bm = getSystemService(BatteryManager.class);
            while (running) {
                byte[] frame = new byte[Protocol.FRAME];
                int off = 1;
                while (off < frame.length && running) {
                    int n = rec.read(frame, off, frame.length - off);
                    if (n <= 0) throw new IOException("Mikrofonfehler " + n);
                    off += n;
                }
                frame[0] = (byte) bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                for (BlockingQueue<byte[]> q : clients) {
                    if (!q.offer(frame)) { q.poll(); q.offer(frame); }
                }
            }
        } catch (Exception e) {
            status = "Fehler: " + e.getMessage();   // Elterngeraet schlaegt dann Alarm
        } finally {
            if (rec != null) rec.release();
        }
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
                    sockets.add(s);
                    new Thread(() -> send(s, p, out)).start();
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
        status = "Verbunden: " + clients.size() + " Elterngerät(e)";
        try {
            while (running) {
                byte[] f = q.poll(1, TimeUnit.SECONDS);
                if (f != null) p.write(out, f);
            }
        } catch (Exception ignored) {
        } finally {
            clients.remove(q);
            sockets.remove(s);
            try { s.close(); } catch (IOException ignored) {}
            status = clients.isEmpty() ? "Warte auf Elterngerät …"
                    : "Verbunden: " + clients.size() + " Elterngerät(e)";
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
