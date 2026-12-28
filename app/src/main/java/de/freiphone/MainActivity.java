package de.freiphone;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.net.nsd.*;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;

public class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LinearLayout root;
    private Runnable tick;
    private NsdManager nsd;
    private NsdManager.DiscoveryListener discovery;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("freiphone", MODE_PRIVATE);
        ParentService.threshold = prefs.getInt("threshold", 15);
        List<String> need = new ArrayList<>();
        need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS);
        requestPermissions(need.toArray(new String[0]), 1);
        askBattery();
        if (ParentService.active) parent();
        else if (BabyService.active || "baby".equals(prefs.getString("role", ""))) baby();
        else home();
    }

    private void screen(String title) {
        stopDiscovery();
        ui.removeCallbacksAndMessages(null);
        tick = null;
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (24 * getResources().getDisplayMetrics().density);
        root.setPadding(p, p, p, p);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(root);
        setContentView(scroll);
        text(title, 28);
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setPadding(0, 12, 0, 12);
        root.addView(t);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(s);
        x.setOnClickListener(l);
        root.addView(x);
        return x;
    }

    private EditText input(String hint, String value, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setInputType(type);
        root.addView(e);
        return e;
    }

    private void every(Runnable r) {
        tick = new Runnable() {
            public void run() { r.run(); ui.postDelayed(this, 300); }
        };
        tick.run();
    }

    private void home() {
        screen("Freiphone");
        text("Welches Gerät ist das?", 18);
        button("Babygerät (beim Kind)", v -> baby());
        button("Elterngerät (bei dir)", v -> parent());
    }

    private void baby() {
        screen("Babygerät");
        String code = prefs.getString("babycode", null);
        if (code == null) {
            code = String.format(Locale.ROOT, "%06d", new SecureRandom().nextInt(1000000));
            prefs.edit().putString("babycode", code).apply();
        }
        final String c = code;
        text("Code: " + code, 32);
        text("IP-Adresse: " + ip(), 18);
        TextView state = text("", 18);
        prefs.edit().putString("role", "baby").apply();
        button("Bereit schalten", v -> startBaby(c));
        button("Beenden", v -> {
            prefs.edit().remove("role").apply();
            stopService(new Intent(this, BabyService.class));
            home();
        });
        text("Sobald \"Bereit\" angezeigt wird, steuerst du alles vom Elterngerät. Die App startet "
                + "beim Öffnen von selbst in diesen Zustand.", 14);
        text("Gerät ans Ladekabel, mindestens 1 m vom Bett entfernt, Kabel außer Reichweite.", 14);
        every(() -> state.setText(BabyService.active ? BabyService.status : "Nicht aktiv"));
        if (hasMic()) startBaby(c);
    }

    private boolean hasMic() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void startBaby(String code) {
        if (!hasMic()) {
            toast("Bitte Mikrofon erlauben");
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
        } else if (!ParentService.active) {
            startForegroundService(new Intent(this, BabyService.class).putExtra("code", code));
        }
    }

    private void parent() {
        screen("Elterngerät");
        int num = InputType.TYPE_CLASS_NUMBER;
        EditText host = input("IP-Adresse Babygerät (wird gesucht)", prefs.getString("host", ""),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText code = input("6-stelliger Code", prefs.getString("code", ""), num);
        button("Verbinden", v -> {
            String h = host.getText().toString().trim(), c = code.getText().toString().trim();
            if (h.isEmpty() || c.length() != 6) { toast("IP-Adresse und Code eingeben"); return; }
            if (BabyService.active) return;
            prefs.edit().putString("host", h).putString("code", c).apply();
            stopService(new Intent(this, ParentService.class));
            ui.postDelayed(() -> startForegroundService(new Intent(this, ParentService.class)
                    .putExtra("host", h).putExtra("code", c)), 300);
        });
        button("Beenden", v -> { stopService(new Intent(this, ParentService.class)); home(); });
        Button mic = button("", v -> ParentService.wantMic = !ParentService.wantMic);
        TextView state = text("", 22);
        ProgressBar meter = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(meter);
        TextView label = text("", 14);
        SeekBar bar = new SeekBar(this);
        bar.setMax(90);
        bar.setProgress(ParentService.threshold);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                ParentService.threshold = p;
                prefs.edit().putInt("threshold", p).apply();
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        root.addView(bar);
        CheckBox always = new CheckBox(this);
        always.setText("Immer mithören");
        always.setChecked(ParentService.listenAlways);
        always.setOnCheckedChangeListener((x, on) -> ParentService.listenAlways = on);
        root.addView(always);
        TextView warn = text("", 16);
        AudioManager am = getSystemService(AudioManager.class);
        every(() -> {
            mic.setEnabled(ParentService.active);
            mic.setText(!ParentService.active || ParentService.wantMic
                    ? "Babygerät: Mikrofon pausieren" : "Babygerät: Mikrofon starten");
            state.setText(ParentService.active ? ParentService.status : "Nicht verbunden");
            meter.setProgress(ParentService.active ? ParentService.level : 0);
            label.setText("Ton ab Pegel " + ParentService.threshold + " (links = empfindlicher)");
            boolean mute = am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
                    || am.getStreamVolume(AudioManager.STREAM_ALARM) == 0;
            warn.setText(mute ? "⚠ Medien- oder Weckerlautstärke ist aus!" : "");
        });
        discover(host);
    }

    private void discover(EditText field) {
        nsd = getSystemService(NsdManager.class);
        discovery = new NsdManager.DiscoveryListener() {
            public void onDiscoveryStarted(String t) {}
            public void onDiscoveryStopped(String t) {}
            public void onStartDiscoveryFailed(String t, int e) {}
            public void onStopDiscoveryFailed(String t, int e) {}
            public void onServiceLost(NsdServiceInfo s) {}
            @SuppressWarnings("deprecation")
            public void onServiceFound(NsdServiceInfo s) {
                nsd.resolveService(s, new NsdManager.ResolveListener() {
                    public void onResolveFailed(NsdServiceInfo i, int e) {}
                    public void onServiceResolved(NsdServiceInfo i) {
                        String a = i.getHost().getHostAddress();
                        ui.post(() -> field.setText(a));
                    }
                });
            }
        };
        nsd.discoverServices(Protocol.SERVICE, NsdManager.PROTOCOL_DNS_SD, discovery);
    }

    private void stopDiscovery() {
        if (discovery != null) nsd.stopServiceDiscovery(discovery);
        discovery = null;
    }

    private static String ip() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || !(n.getName().startsWith("wlan") || n.getName().startsWith("ap")
                        || n.getName().startsWith("swlan"))) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address) out.add(a.getHostAddress());
            }
        } catch (SocketException ignored) {}
        return out.isEmpty() ? "kein WLAN" : String.join(", ", out);
    }

    @SuppressLint("BatteryLife")
    private void askBattery() {
        if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    @Override protected void onDestroy() {
        stopDiscovery();
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
