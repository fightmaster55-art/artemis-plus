package de.max.sessiondeck.pad;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.core.util.Consumer;
import androidx.window.area.WindowAreaCapability;
import androidx.window.area.WindowAreaController;
import androidx.window.area.WindowAreaInfo;
import androidx.window.area.WindowAreaPresentationSessionCallback;
import androidx.window.area.WindowAreaSessionPresenter;
import androidx.window.java.area.WindowAreaControllerCallbackAdapter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * Shows the paddle zones on the Fold's cover display while it is unfolded (Android 14 rear display
 * presentation). Touch there is undocumented but reported to work on Fold 6/7; the status says what happened.
 */
final class RearPaddles {
    private static final String TAG = "DeckPad";

    private final Activity act;
    private final PaddleView.Sink sink;
    private final Executor main;
    private WindowAreaController wac;
    private WindowAreaControllerCallbackAdapter adapter;
    private Consumer<List<WindowAreaInfo>> listener;
    private WindowAreaInfo rear;
    private WindowAreaSessionPresenter session;
    private List<String> zones = new ArrayList<>();
    private boolean wanted;
    private String status = "noch nicht geprüft";

    RearPaddles(Activity act, PaddleView.Sink sink) {
        this.act = act;
        this.sink = sink;
        Handler h = new Handler(Looper.getMainLooper());
        this.main = h::post;
    }

    String status() { return status; }

    boolean active() { return session != null; }

    void start(List<String> zoneActions) {
        zones = new ArrayList<>(zoneActions);
        wanted = !zones.isEmpty();
        if (!wanted) { stop(); return; }
        if (Build.VERSION.SDK_INT < 34) { status = "braucht Android 14"; return; }
        try {
            if (adapter == null) {
                wac = WindowAreaController.getOrCreate();
                adapter = new WindowAreaControllerCallbackAdapter(wac);
                listener = this::onInfos;
                adapter.addWindowAreaInfoListListener(main, listener);
            } else if (session != null) {
                session.setContentView(new PaddleView(session.getContext(), zones, sink));
            } else {
                tryPresent();
            }
        } catch (Throwable t) {
            status = "nicht unterstützt (" + t.getClass().getSimpleName() + ")";
            Log.w(TAG, "rear display", t);
        }
    }

    void stop() {
        wanted = false;
        if (session != null) {
            try { session.close(); } catch (Throwable t) { Log.w(TAG, "close", t); }
            session = null;
        }
    }

    void release() {
        stop();
        if (adapter != null && listener != null) {
            try { adapter.removeWindowAreaInfoListListener(listener); } catch (Throwable ignored) { }
        }
        adapter = null;
    }

    private void onInfos(List<WindowAreaInfo> infos) {
        rear = null;
        for (WindowAreaInfo i : infos) if (i.getType() == WindowAreaInfo.Type.TYPE_REAR_FACING) rear = i;
        if (rear == null) { status = "kein Außenbildschirm gemeldet"; return; }
        WindowAreaCapability cap = rear.getCapability(WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA);
        WindowAreaCapability.Status s = cap == null ? null : cap.getStatus();
        if (session != null) return;
        if (s == WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE) { status = "verfügbar"; tryPresent(); }
        else if (s == WindowAreaCapability.Status.WINDOW_AREA_STATUS_UNSUPPORTED) status = "vom System nicht freigegeben";
        else status = "gerade nicht verfügbar (Fold zugeklappt?)";
    }

    private void tryPresent() {
        if (!wanted || rear == null || session != null) return;
        WindowAreaCapability cap = rear.getCapability(WindowAreaCapability.Operation.OPERATION_PRESENT_ON_AREA);
        if (cap == null || cap.getStatus() != WindowAreaCapability.Status.WINDOW_AREA_STATUS_AVAILABLE) return;
        try {
            wac.presentContentOnWindowArea(rear.getToken(), act, main, new WindowAreaPresentationSessionCallback() {
                @Override public void onSessionStarted(WindowAreaSessionPresenter p) {
                    session = p;
                    status = "aktiv";
                    if (!wanted) { stop(); return; }
                    p.setContentView(new PaddleView(p.getContext(), zones, sink));
                }
                @Override public void onSessionEnded(Throwable t) {
                    session = null;
                    status = t == null ? "beendet" : "Fehler: " + t.getMessage();
                    if (t != null) Log.w(TAG, "rear session", t);
                }
                @Override public void onContainerVisibilityChanged(boolean visible) { }
            });
        } catch (Throwable t) {
            status = "Fehler: " + t.getMessage();
            Log.w(TAG, "present", t);
        }
    }
}
