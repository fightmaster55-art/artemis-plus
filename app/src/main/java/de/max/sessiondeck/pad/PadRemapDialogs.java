package de.max.sessiondeck.pad;

import android.app.AlertDialog;
import android.content.Context;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Dialogs for the rear display paddles and for remapping buttons of an external controller (later the Fold-Grip). */
final class PadRemapDialogs {
    private final PadController ctl;
    private final Context c;
    private final List<String> names;

    PadRemapDialogs(PadController ctl, Context c, List<String> names) { this.ctl = ctl; this.c = c; this.names = names; }

    void paddles() {
        PadModel.Profile p = ctl.profile();
        List<String> items = new ArrayList<>();
        items.add("Außenbildschirm: " + ctl.rearStatus());
        items.add("Anzahl Zonen: " + p.paddles.size());
        for (int i = 0; i < p.paddles.size(); i++) items.add("Zone " + (i + 1) + ": " + PadAction.parse(p.paddles.get(i)).label());
        PadPicker.list(c, "Paddles hinten", items.toArray(new String[0]), i -> {
            if (i == 0) { ctl.restartRear(); return; }
            if (i == 1) {
                PadPicker.list(c, "Zonen auf dem Außenbildschirm", new String[]{"0 (aus)", "1", "2", "3", "4"}, n -> {
                    while (p.paddles.size() > n) p.paddles.remove(p.paddles.size() - 1);
                    while (p.paddles.size() < n) p.paddles.add("none");
                    ctl.changed();
                    ctl.restartRear();
                });
                return;
            }
            int z = i - 2;
            PadPicker.action(c, "Zone " + (z + 1), names, a -> { p.paddles.set(z, a); ctl.changed(); ctl.restartRear(); });
        });
    }

    void remap() {
        PadModel.Profile p = ctl.profile();
        List<String> keys = new ArrayList<>(p.remap.keySet());
        List<String> items = new ArrayList<>();
        items.add("+ Taste am Controller drücken …");
        for (Map.Entry<String, String> m : p.remap.entrySet())
            items.add(keyName(m.getKey()) + "  →  " + PadAction.parse(m.getValue()).label());
        PadPicker.list(c, "Controller-Tasten (antippen = löschen)", items.toArray(new String[0]), i -> {
            if (i == 0) { capture(); return; }
            p.remap.remove(keys.get(i - 1));
            ctl.changed();
        });
    }

    static String keyName(String code) {
        try { return KeyEvent.keyCodeToString(Integer.parseInt(code)).replace("KEYCODE_", ""); }
        catch (NumberFormatException e) { return code; }
    }

    private void capture() {
        AlertDialog d = PadPicker.dialog(c, "Taste am Controller drücken")
                .setMessage("Drück die Taste am Bluetooth- oder USB-Controller, die du umbelegen willst.")
                .setNegativeButton("Abbrechen", null).create();
        d.setOnKeyListener((dlg, code, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN || ev.getDevice() == null || ev.getDevice().isVirtual()) return false;
            dlg.dismiss();
            PadPicker.action(c, keyName(String.valueOf(code)) + " belegen mit", names, a -> {
                ctl.profile().remap.put(String.valueOf(code), a);
                ctl.changed();
            });
            return true;
        });
        d.show();
    }
}
