package de.max.sessiondeck.pairing;

import android.Manifest;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.limelight.BuildConfig;
import com.limelight.LimeLog;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerService;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.max.sessiondeck.ui.DeckUi;
import de.max.sessiondeck.ui.HomeActivity;

/**
 * Scans Rubylight's pairing QR code, adds the PC and pairs with it. A scan pairs at once. A link that another app opens
 * (the phone's camera app, but also any web page) is only shown, and pairs after a tap on "Koppeln".
 */
public final class QrPairActivity extends AppCompatActivity {
    private static final String WHERE = "Auf dem PC: Rubylight öffnen → Geräte → Gerät koppeln.";

    private final ExecutorService frames = Executors.newSingleThreadExecutor(), io = Executors.newSingleThreadExecutor();
    private DeckUi ui;
    private LinearLayout page;
    private TextView hint;
    private ProcessCameraProvider camera;
    private ComputerManagerService.ComputerManagerBinder pcs;
    private PairLink waiting;       // chosen before the PC service was there
    private boolean scanning, busy, askedInSettings;
    private final ActivityResultLauncher<String> permission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> { if (ok) scan(); else noCamera(); });

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            pcs = (ComputerManagerService.ComputerManagerBinder) b;
            if (waiting != null) { PairLink l = waiting; waiting = null; pair(l); }
        }
        @Override public void onServiceDisconnected(ComponentName n) { pcs = null; }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new DeckUi(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(24));
        setContentView(page);
        bindService(new Intent(this, ComputerManagerService.class), connection, Service.BIND_AUTO_CREATE);
        if (Intent.ACTION_VIEW.equals(getIntent().getAction())) ask(PairLink.parse(getIntent().getDataString()));
        else if (allowed()) scan();
        else { noCamera(); if (state == null) permission.launch(Manifest.permission.CAMERA); }
    }

    @Override protected void onResume() {
        super.onResume();
        if (askedInSettings && allowed()) { askedInSettings = false; scan(); }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        unbindService(connection);
        frames.shutdown();
        io.shutdownNow();
    }

    private boolean allowed() { return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED; }

    // --- pages ---

    private void noCamera() {
        title("QR-Code scannen", "Artemis+ braucht dafür die Kamera. Die Bilder bleiben auf dem Handy.");
        button("Kamera erlauben", true, v -> {
            // after two refusals Android no longer asks, only the settings help
            if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) { permission.launch(Manifest.permission.CAMERA); return; }
            askedInSettings = true;
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
        });
    }

    private void scan() {
        title("QR-Code scannen", WHERE);
        PreviewView view = new PreviewView(this);
        view.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);   // a TextureView, so the corners can be round
        ui.clip(view, 28);
        LinearLayout.LayoutParams lp = DeckUi.lp(DeckUi.MATCH, 0, 1);
        lp.topMargin = ui.dp(20);
        page.addView(view, lp);
        hint = text("Halte die Kamera auf den Code.", 15, ui.sub, 16);
        hint.setGravity(Gravity.CENTER);
        scanning = true;
        ListenableFuture<ProcessCameraProvider> provider = ProcessCameraProvider.getInstance(this);
        provider.addListener(() -> {
            if (isDestroyed() || !scanning) return;
            try { camera = provider.get(); bind(view); }
            catch (Exception e) {   // no camera, or another app holds it
                LimeLog.warning("deck qr: " + e);
                hint.setText("Die Kamera startet nicht. Schließe andere Kamera-Apps und versuch es nochmal.");
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bind(PreviewView view) throws Exception {
        Preview preview = new Preview.Builder().build();
        preview.setSurfaceProvider(view.getSurfaceProvider());
        // the code is dense (about 80 squares a side), the default 640x480 would need it to fill the picture
        ImageAnalysis analysis = new ImageAnalysis.Builder().setResolutionSelector(new ResolutionSelector.Builder().setResolutionStrategy(
                new ResolutionStrategy(new Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()).build();
        analysis.setAnalyzer(frames, this::look);
        camera.unbindAll();
        camera.bindToLifecycle(this, camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                ? CameraSelector.DEFAULT_BACK_CAMERA : CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis);
    }

    private void look(ImageProxy image) {
        try (image) {
            ImageProxy.PlaneProxy p = image.getPlanes()[0];
            String text = QrCodes.read(p.getBuffer(), image.getWidth(), image.getHeight(), p.getRowStride());
            if (text != null) runOnUiThread(() -> read(text));
        }
    }

    void read(String text) {
        if (!scanning || isFinishing() || isDestroyed()) return;
        PairLink link = PairLink.parse(text);
        if (link != null) { pair(link); return; }
        hint.setText(PairLink.isLink(text) ? "Diesen Code von Rubylight versteht Artemis+ nicht." : "Das ist kein Kopplungs-Code von Rubylight. " + WHERE);
    }

    /** For a link from outside the app. */
    private void ask(PairLink link) {
        if (link == null) { failed("Dieser Kopplungs-Link ist ungültig."); return; }
        title("Mit diesem PC koppeln?", (link.name.isEmpty() ? "" : link.name + "\n") + link.address());
        text("Koppeln nur, wenn du den Code gerade selbst auf deinem PC geöffnet hast.", 14, ui.sub, 12);
        button("Koppeln", true, v -> pair(link)).setFilterTouchesWhenObscured(true);
        button("Abbrechen", false, v -> finish());
    }

    private void pair(PairLink link) {
        if (busy) return;
        title("Koppeln …", (link.name.isEmpty() ? "" : link.name + "\n") + link.address());
        ComputerManagerService.ComputerManagerBinder b = pcs;
        if (b == null) { waiting = link; return; }
        busy = true;
        io.execute(() -> {
            String name = null, error = null;
            try {
                b.waitForReady();
                name = QrPairing.run(link, b, PlatformBinding.getCryptoProvider(this));
            } catch (QrPairing.Failed e) { error = e.getMessage(); }
            catch (InterruptedException e) { return; }   // the screen was closed
            final String n = name, why = error;
            runOnUiThread(() -> {
                busy = false;
                if (isDestroyed()) return;
                if (why != null) failed(why); else done(n);
            });
        });
    }

    private void done(String name) {
        Toast.makeText(this, name + " ist gekoppelt", Toast.LENGTH_LONG).show();
        // the screens to add a PC are done too
        startActivity(new Intent(this, BuildConfig.DECK_SHELL ? PcView.class : HomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    private void failed(String why) {
        title("Koppeln hat nicht geklappt", why);
        button("Nochmal scannen", true, v -> { if (allowed()) scan(); else { noCamera(); permission.launch(Manifest.permission.CAMERA); } });
        button("Schließen", false, v -> finish());
    }

    // --- views ---

    /** Starts a new page; the camera stops. */
    private void title(String s, String sub) {
        scanning = false;
        if (camera != null) camera.unbindAll();
        page.removeAllViews();
        text(s, 24, ui.text, 0);
        text(sub, 15, ui.sub, 8);
    }

    private TextView text(String s, float sp, int color, float top) {
        TextView t = ui.label(s, sp, color, sp > 20 ? R.font.figtree_semibold : R.font.figtree_medium);
        t.setMaxLines(12);
        t.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams lp = DeckUi.lp(DeckUi.MATCH, DeckUi.WRAP, 0);
        lp.topMargin = ui.dp(top);
        page.addView(t, lp);
        return t;
    }

    private View button(String s, boolean primary, View.OnClickListener l) {
        LinearLayout b = ui.pill(0, s, primary ? ui.action : ui.s0, ui.text);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = DeckUi.lp(DeckUi.WRAP, ui.dp(52), 0);
        lp.topMargin = ui.dp(primary ? 24 : 12);
        page.addView(b, lp);
        return b;
    }
}
