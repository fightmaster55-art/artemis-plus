package de.max.sessiondeck.pad;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/** Edit-mode dialogs: add fields, change a field, manage profiles. Every change ends in ctl.changed(). */
final class PadEditor {
    private final PadController ctl;
    private final Context c;

    PadEditor(PadController ctl, Context c) { this.ctl = ctl; this.c = c; }

    private PadModel.Profile p() { return ctl.profile(); }

    private List<String> names() {
        List<String> l = new ArrayList<>();
        for (PadModel.Profile p : ctl.data().profiles) l.add(p.name);
        return l;
    }

    void addElement() {
        String[] kinds = {"Taste", "Trackpad", "Stick", "Steuerkreuz"};
        PadPicker.list(c, "Neues Feld", kinds, k -> {
            PadModel.Element e = new PadModel.Element();
            switch (k) {
                case 1: e.kind = PadModel.TRACKPAD; e.w = 10; e.h = 8; break;
                case 2: e.kind = PadModel.STICK; e.w = 8; e.h = 8; break;
                case 3: e.kind = PadModel.DPAD; e.w = 8; e.h = 8; e.dirs = new String[]{"key:DPAD_UP", "key:DPAD_DOWN", "key:DPAD_LEFT", "key:DPAD_RIGHT"}; break;
                default: e.w = 3; e.h = 3;
            }
            place(e);
            p().elements.add(e);
            ctl.select(e);
            ctl.changed();
            if (k == 0) PadPicker.action(c, "Taste belegt mit", names(), a -> { e.action = a; ctl.changed(); });
        });
    }

    /** First free spot, row by row; the top-left corner when the grid is full. */
    private void place(PadModel.Element e) {
        PadModel.Profile p = p();
        e.w = Math.min(e.w, p.cols); e.h = Math.min(e.h, p.rows);
        for (int y = 0; y + e.h <= p.rows; y++)
            for (int x = 0; x + e.w <= p.cols; x++) {
                e.x = x; e.y = y;
                if (free(e)) return;
            }
        e.x = 0; e.y = 0;
    }

    private boolean free(PadModel.Element e) {
        for (PadModel.Element o : p().elements)
            if (e.x < o.x + o.w && o.x < e.x + e.w && e.y < o.y + o.h && o.y < e.y + e.h) return false;
        return true;
    }

    void elementMenu(PadModel.Element e) {
        if (e == null) { addElement(); return; }
        List<String> items = new ArrayList<>();
        List<Runnable> runs = new ArrayList<>();
        switch (e.kind) {
            case PadModel.BUTTON:
                items.add("Belegung: " + PadAction.parse(e.action).label());
                runs.add(() -> PadPicker.action(c, "Belegung", names(), a -> { e.action = a; ctl.changed(); }));
                items.add(e.toggle ? "Umschalten: an (Tippen hält)" : "Umschalten: aus (gedrückt halten)");
                runs.add(() -> { e.toggle = !e.toggle; ctl.changed(); });
                break;
            case PadModel.TRACKPAD:
                items.add("Empfindlichkeit: " + e.sens);
                runs.add(() -> {
                    String[] s = {"0.5", "0.75", "1.0", "1.5", "2.0", "2.5", "3.0"};
                    PadPicker.list(c, "Empfindlichkeit", s, i -> { e.sens = Float.parseFloat(s[i]); ctl.changed(); });
                });
                items.add(e.gestures ? "Gesten: an" : "Gesten: aus");
                runs.add(() -> { e.gestures = !e.gestures; ctl.changed(); });
                break;
            case PadModel.STICK:
                items.add("Ziel: " + (e.target.equals("rs") ? "Rechter Stick" : e.target.equals("keys") ? "Tasten" : "Linker Stick"));
                runs.add(() -> PadPicker.list(c, "Stick steuert", new String[]{"Linker Stick", "Rechter Stick", "Tasten (z. B. WASD)"}, i -> {
                    e.target = i == 0 ? "ls" : i == 1 ? "rs" : "keys";
                    if (i == 2 && e.dirs == null) e.dirs = new String[]{"key:W", "key:S", "key:A", "key:D"};
                    ctl.changed();
                }));
                if (e.target.equals("keys")) { items.add("Richtungen belegen"); runs.add(() -> dirs(e, 0)); }
                break;
            case PadModel.DPAD:
                items.add("Richtungen belegen");
                runs.add(() -> dirs(e, 0));
                break;
        }
        items.add("Beschriftung" + (e.label != null ? ": " + e.label : ""));
        runs.add(() -> PadPicker.text(c, "Beschriftung (leer = automatisch)", e.label, t -> { e.label = t.isEmpty() ? null : t; ctl.changed(); }));
        items.add("Kopieren");
        runs.add(() -> { PadModel.Element n = e.copy(); place(n); p().elements.add(n); ctl.select(n); ctl.changed(); });
        items.add("Nach vorn");
        runs.add(() -> { p().elements.remove(e); p().elements.add(e); ctl.changed(); });
        items.add("Löschen");
        runs.add(() -> { p().elements.remove(e); ctl.select(null); ctl.changed(); });
        PadPicker.list(c, e.shownLabel().isEmpty() ? kindName(e.kind) : e.shownLabel(), items.toArray(new String[0]), i -> runs.get(i).run());
    }

    private static String kindName(String k) {
        switch (k) { case PadModel.TRACKPAD: return "Trackpad"; case PadModel.STICK: return "Stick"; case PadModel.DPAD: return "Steuerkreuz"; default: return "Taste"; }
    }

    /** Asks for up, down, left, right in turn. */
    private void dirs(PadModel.Element e, int i) {
        if (i == 4) { ctl.changed(); return; }
        if (e.dirs == null || e.dirs.length != 4) e.dirs = new String[]{"none", "none", "none", "none"};
        String[] names = {"Hoch", "Runter", "Links", "Rechts"};
        PadPicker.action(c, names[i] + " (jetzt: " + PadAction.parse(e.dirs[i]).label() + ")", names(), a -> { e.dirs[i] = a; dirs(e, i + 1); });
    }

    /** New profile: empty, a copy of the current one, or one of the starting profiles; then straight into edit mode. */
    void newProfile(Runnable thenEdit) {
        PadModel.Data d = ctl.data();
        String[] from = {"Leer", "Kopie von „" + p().name + "“", "Vorlage Desktop (QWERTZ)", "Vorlage Spiel", "Vorlage Controller", "Vorlage Legion Go 2 (fast quadratisch)", "Vorlage Legion Go 2 (breit)"};
        PadPicker.list(c, "Neues Profil aus", from, k -> PadPicker.text(c, "Name", d.uniqueName(k == 0 ? "Neu" : k == 1 ? p().name : k >= 5 ? "Legion Go 2" : from[k].substring(8).split(" ")[0]), t -> {
            String name = d.uniqueName(t.isEmpty() ? "Neu" : t);
            PadModel.Profile n;
            switch (k) {
                case 1: n = p().copy(name); break;
                case 2: n = PadDefaults.desktop(); break;
                case 3: n = PadDefaults.game(); break;
                case 4: n = PadDefaults.controller(); break;
                case 5: n = LegionGo2.square(); break;
                case 6: n = LegionGo2.wide(); break;
                default: n = new PadModel.Profile();
            }
            n.name = name;
            d.profiles.add(n);
            ctl.switchProfile(n.name);
            if (thenEdit != null) thenEdit.run();
        }));
    }

    /** Panel height, live while dragging. */
    void height() {
        PadModel.Profile p = p();
        int start = p.height;
        PadPicker.slider(c, "Höhe der Fläche", 14, p.overlay ? 100 : 85, 1, start == 0 ? 14 : start,
                v -> v <= 14 ? (p.overlay ? "Automatisch (ganzer Bildschirm)" : "Automatisch (aus dem Raster)") : v + " % vom Bildschirm",
                v -> { p.height = v <= 14 ? 0 : v; ctl.applyHeight(); ctl.changed(); });
    }

    /** Opacity, live while dragging: the whole overlay, or the background of a panel. */
    void alpha() {
        PadModel.Profile p = p();
        PadPicker.slider(c, "Deckkraft", 20, 100, 5, p.alpha, v -> v + " %", v -> { p.alpha = v; ctl.changed(); });
    }

    void profileMenu() {
        PadModel.Data d = ctl.data();
        PadModel.Profile p = p();
        List<String> items = new ArrayList<>(java.util.Arrays.asList("Wechseln zu …", "Neues Profil …", "Profil kopieren", "Umbenennen",
                "Raster: " + p.cols + " × " + p.rows, "Höhe: " + (p.height == 0 ? "automatisch" : p.height + " %"), "Deckkraft: " + p.alpha + " %",
                "Paddles hinten (" + p.paddles.size() + ")", "Controller-Tasten umbelegen (" + p.remap.size() + ")",
                "Profil löschen", "Startprofile wieder hinzufügen",
                "Lage: " + (p.overlay ? "über dem Bild" : "eigene Fläche unten"), "Vibration: " + (p.silent ? "aus" : "an")));
        if (p.device != null) items.add("Auf Original zurücksetzen");
        PadPicker.list(c, "Profil " + p.name, items.toArray(new String[0]), i -> {
            switch (i) {
                case 0: PadPicker.list(c, "Profil", names().toArray(new String[0]), k -> ctl.switchProfile(d.profiles.get(k).name)); break;
                case 1: newProfile(null); break;
                case 2: { PadModel.Profile n = p.copy(d.uniqueName(p.name)); d.profiles.add(n); ctl.switchProfile(n.name); break; }
                case 3: PadPicker.text(c, "Name", p.name, t -> { if (!t.isEmpty() && d.byName(t) == null) { p.name = t; d.active = t; d.switchTo(t); ctl.changed(); } }); break;
                case 4: PadPicker.number(c, "Spalten (4-80)", p.cols, cols -> PadPicker.number(c, "Zeilen (2-60)", p.rows, rows -> {
                    p.cols = cols; p.rows = rows; p.clamp(); ctl.relayout();
                })); break;
                case 5: height(); break;
                case 6: alpha(); break;
                case 7: new PadRemapDialogs(ctl, c, names()).paddles(); break;
                case 8: new PadRemapDialogs(ctl, c, names()).remap(); break;
                case 9:
                    if (d.profiles.size() < 2) return;
                    PadPicker.dialog(c, "Profil „" + p.name + "“ löschen?").setPositiveButton("Löschen", (x, w) -> {
                        d.profiles.remove(p); ctl.switchProfile(d.profiles.get(0).name);
                    }).setNegativeButton("Abbrechen", null).show();
                    break;
                case 10:
                    for (PadModel.Profile n : PadDefaults.data().profiles) { n.name = d.uniqueName(n.name); d.profiles.add(n); }
                    ctl.changed();
                    break;
                case 11: p.overlay = !p.overlay; p.clamp(); ctl.switchProfile(p.name); break;
                case 12: p.silent = !p.silent; ctl.changed(); break;
                case 13:
                    PadPicker.dialog(c, "Profil „" + p.name + "“ zurücksetzen?").setMessage("Anordnung, Belegung und Einstellungen sind danach wieder wie am Anfang.")
                            .setPositiveButton("Zurücksetzen", (x, w) -> { LegionGo2.reset(p); ctl.switchProfile(p.name); })
                            .setNegativeButton("Abbrechen", null).show();
                    break;
            }
        });
    }
}
