package de.max.sessiondeck.pad;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Saved pad data (Gson POJOs). Positions and sizes are in grid cells. */
public final class PadModel {
    private PadModel() {}

    public static final String BUTTON = "button", TRACKPAD = "trackpad", STICK = "stick", DPAD = "dpad";

    public static final class Element {
        public String kind = BUTTON;
        public int x, y, w = 2, h = 2;
        public String label;                 // null: derived from the action
        public String action = "none";       // button
        public boolean toggle;               // button: tap to hold, tap again to release
        public String target = "ls";         // stick: ls, rs, keys (uses dirs)
        public String[] dirs;                // stick "keys" and dpad: up, down, left, right
        public float sens = 1f;              // trackpad / right-stick-as-mouse speed
        public boolean gestures = true;      // trackpad: 2-finger scroll, 3-finger right click, edge swipe

        public Element copy() {
            Element e = new Element();
            e.kind = kind; e.x = x; e.y = y; e.w = w; e.h = h; e.label = label; e.action = action; e.toggle = toggle;
            e.target = target; e.dirs = dirs == null ? null : dirs.clone(); e.sens = sens; e.gestures = gestures;
            return e;
        }

        public boolean contains(float cx, float cy) { return cx >= x && cx < x + w && cy >= y && cy < y + h; }

        public String shownLabel() {
            if (label != null && !label.isEmpty()) return label;
            switch (kind) {
                case TRACKPAD: return "";
                case STICK: return target.equals("rs") ? "R" : target.equals("keys") ? "" : "L";
                case DPAD: return "";
                default: return PadAction.parse(action).label();
            }
        }
    }

    public static final class Profile {
        public String name = "Profil";
        public int cols = 40, rows = 20;
        public int alpha = 85;                              // panel background opacity in percent
        public boolean overlay;                             // whole screen over the picture instead of a panel below it
        public String device;                               // Legion Go 2 variant (LegionGo2), survives renaming; null = none
        public boolean silent;                              // no vibration on touch
        public int height;                                  // panel height in percent of the screen, 0 = from the grid
        public List<Element> elements = new ArrayList<>();
        public List<String> paddles = new ArrayList<>();    // rear display zones, 0-4
        public Map<String, String> remap = new LinkedHashMap<>(); // external controller key code -> action

        public Profile copy(String newName) {
            Profile p = new Profile();
            p.name = newName; p.cols = cols; p.rows = rows; p.alpha = alpha; p.overlay = overlay; p.device = device; p.silent = silent; p.height = height;
            for (Element e : elements) p.elements.add(e.copy());
            p.paddles.addAll(paddles);
            p.remap.putAll(remap);
            return p;
        }

        /** Topmost element under a cell position, or null. */
        public Element at(float cx, float cy) {
            for (int i = elements.size() - 1; i >= 0; i--) if (elements.get(i).contains(cx, cy)) return elements.get(i);
            return null;
        }

        /** Keeps every element inside the grid with at least one cell. */
        public void clamp() {
            cols = Math.max(4, Math.min(80, cols));
            rows = Math.max(2, Math.min(60, rows));
            height = height <= 0 ? 0 : Math.max(15, Math.min(overlay ? 100 : 85, height));
            for (Element e : elements) {
                e.w = Math.max(1, Math.min(cols, e.w));
                e.h = Math.max(1, Math.min(rows, e.h));
                e.x = Math.max(0, Math.min(cols - e.w, e.x));
                e.y = Math.max(0, Math.min(rows - e.h, e.y));
            }
            while (paddles.size() > 4) paddles.remove(paddles.size() - 1);
        }
    }

    public static final class Data {
        public int version = PadDefaults.VERSION;
        public String active;
        public boolean visible;
        public boolean rearOff;                             // cover display switched off by hand
        public List<Profile> profiles = new ArrayList<>();
        public Map<String, String> deviceProfiles = new LinkedHashMap<>();   // device variant -> profile used last for it

        public String padProfile;                           // ordinary (not Legion) profile used last

        /** Profile the Deck-Pad entry opens: the current one, or coming from Legion Go 2 the ordinary one used last; null when all are deleted. */
        public Profile ordinary() {
            Profile p = current();
            if (p != null && p.device == null) return p;
            p = byName(padProfile);
            if (p != null && p.device == null) return p;
            for (Profile q : profiles) if (q.device == null) return q;
            return null;
        }

        /** Profile the menu entry opens for a device variant: the one used last, else the first; null when all are deleted. */
        public Profile forDevice(String device) {
            Profile p = byName(deviceProfiles.get(device));
            if (p != null && device.equals(p.device)) return p;
            for (Profile q : profiles) if (device.equals(q.device)) return q;
            return null;
        }

        public Profile current() {
            for (Profile p : profiles) if (p.name.equals(active)) return p;
            return profiles.isEmpty() ? null : profiles.get(0);
        }

        public Profile byName(String n) {
            for (Profile p : profiles) if (p.name.equals(n)) return p;
            return null;
        }

        /** next / prev / a profile name; returns the new active profile. */
        public Profile switchTo(String which) {
            Profile cur = current();
            if (cur == null) return null;
            int i = profiles.indexOf(cur), n = profiles.size();
            Profile p;
            if (which.equals("next")) p = profiles.get((i + 1) % n);
            else if (which.equals("prev")) p = profiles.get((i - 1 + n) % n);
            else { p = byName(which); if (p == null) p = cur; }
            if (cur.device == null) padProfile = cur.name;
            if (p.device == null) padProfile = p.name;
            active = p.name;
            if (p.device != null) deviceProfiles.put(p.device, p.name);
            return p;
        }

        public String uniqueName(String base) {
            if (byName(base) == null) return base;
            for (int i = 2; ; i++) if (byName(base + " " + i) == null) return base + " " + i;
        }
    }
}
