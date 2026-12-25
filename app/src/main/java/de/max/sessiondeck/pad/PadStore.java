package de.max.sessiondeck.pad;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/** Loads and saves the pad profiles as one JSON file; a missing or broken file gives the default profiles. */
public final class PadStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final File file;

    public PadStore(File file) { this.file = file; }

    public PadModel.Data load() {
        if (file.exists()) {
            try (Reader r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
                PadModel.Data d = fromJson(r);
                if (d != null) { PadDefaults.upgrade(d); return d; }
            } catch (Exception ignored) {
                // broken file: fall through to defaults, the next save overwrites it
            }
        }
        return PadDefaults.data();
    }

    public void save(PadModel.Data d) throws IOException {
        File tmp = new File(file.getPath() + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            GSON.toJson(d, w);
        }
        if (!tmp.renameTo(file)) throw new IOException("rename failed: " + file);
    }

    public static String toJson(PadModel.Data d) { return GSON.toJson(d); }

    static String toJsonProfile(PadModel.Profile p) { return GSON.toJson(p); }

    /** Parses and repairs: null lists filled, sizes clamped, names unique. Null when there is no usable profile. */
    public static PadModel.Data fromJson(Reader r) {
        PadModel.Data d = GSON.fromJson(r, PadModel.Data.class);
        return repair(d);
    }

    public static PadModel.Data fromJson(String s) { return repair(GSON.fromJson(s, PadModel.Data.class)); }

    static PadModel.Data repair(PadModel.Data d) {
        if (d == null || d.profiles == null) return null;
        java.util.List<PadModel.Profile> ok = new ArrayList<>();
        java.util.Set<String> names = new java.util.HashSet<>();
        for (PadModel.Profile p : d.profiles) {
            if (p == null) continue;
            if (p.name == null || p.name.isEmpty()) p.name = "Profil";
            while (names.contains(p.name)) p.name = p.name + "+";
            names.add(p.name);
            if (p.elements == null) p.elements = new ArrayList<>();
            p.elements.removeIf(e -> e == null || e.kind == null);
            for (PadModel.Element e : p.elements) {
                if (e.action == null) e.action = "none";
                if (e.target == null) e.target = "ls";
                if (e.sens <= 0) e.sens = 1f;
            }
            if (p.paddles == null) p.paddles = new ArrayList<>();
            if (p.remap == null) p.remap = new LinkedHashMap<>();
            p.clamp();
            ok.add(p);
        }
        if (ok.isEmpty()) return null;
        d.profiles = ok;
        if (d.deviceProfiles == null) d.deviceProfiles = new LinkedHashMap<>();
        if (d.current() != null) d.active = d.current().name;
        return d;
    }
}
