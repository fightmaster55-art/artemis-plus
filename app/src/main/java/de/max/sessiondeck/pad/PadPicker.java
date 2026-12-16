package de.max.sessiondeck.pad;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.widget.EditText;

import java.util.ArrayList;
import java.util.List;

/** Small list dialogs for choosing actions, keys, names and numbers. */
final class PadPicker {
    interface Done<T> { void done(T value); }
    interface Label { String of(int value); }

    private PadPicker() {}

    static AlertDialog.Builder dialog(Context c, String title) {
        return new AlertDialog.Builder(c, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title);
    }

    static void list(Context c, String title, String[] items, Done<Integer> done) {
        dialog(c, title).setItems(items, (d, which) -> done.done(which)).setNegativeButton("Abbrechen", null).show();
    }

    /** Any action; profiles: names offered under "Profil wechseln". */
    static void action(Context c, String title, List<String> profiles, Done<String> done) {
        String[] kinds = {"Taste", "Tastenkombi", "Maustaste", "Mausrad", "Controller-Knopf", "Profil wechseln", "Nichts"};
        list(c, title, kinds, k -> {
            switch (k) {
                case 0: key(c, name -> done.done("key:" + name)); break;
                case 1: combo(c, done); break;
                case 2: {
                    String[] l = {"Links", "Rechts", "Mitte", "Zurück", "Vor"};
                    list(c, "Maustaste", l, i -> done.done("mouse:" + PadAction.MOUSE[i]));
                    break;
                }
                case 3: list(c, "Mausrad", new String[]{"Hoch", "Runter"}, i -> done.done(i == 0 ? "wheel:up" : "wheel:down")); break;
                case 4: {
                    String[] l = PadAction.PAD.keySet().toArray(new String[0]);
                    list(c, "Controller-Knopf", l, i -> done.done("pad:" + l[i]));
                    break;
                }
                case 5: {
                    List<String> l = new ArrayList<>();
                    l.add("Nächstes"); l.add("Vorheriges"); l.addAll(profiles);
                    list(c, "Profil", l.toArray(new String[0]), i -> done.done("profile:" + (i == 0 ? "next" : i == 1 ? "prev" : profiles.get(i - 2))));
                    break;
                }
                default: done.done("none");
            }
        });
    }

    static void key(Context c, Done<String> done) {
        List<String> groups = KeyNames.groups();
        list(c, "Taste", groups.toArray(new String[0]), g -> {
            List<String> names = KeyNames.names(groups.get(g));
            String[] shown = new String[names.size()];
            for (int i = 0; i < shown.length; i++) {
                String l = KeyNames.label(names.get(i));
                shown[i] = l.equals(names.get(i)) ? l : l + "   (" + names.get(i) + ")";
            }
            list(c, groups.get(g), shown, i -> done.done(names.get(i)));
        });
    }

    private static void combo(Context c, Done<String> done) {
        String[] mods = {"Strg", "Shift", "Alt", "Win"};
        String[] names = {"CTRL_LEFT", "SHIFT_LEFT", "ALT_LEFT", "META_LEFT"};
        boolean[] on = new boolean[4];
        dialog(c, "Halten dazu").setMultiChoiceItems(mods, on, (d, i, checked) -> on[i] = checked)
                .setPositiveButton("Weiter", (d, w) -> key(c, k -> {
                    StringBuilder b = new StringBuilder();
                    for (int i = 0; i < 4; i++) if (on[i]) b.append(names[i]).append('+');
                    done.done("combo:" + b + k);
                }))
                .setNegativeButton("Abbrechen", null).show();
    }

    static void text(Context c, String title, String start, Done<String> done) {
        EditText t = new EditText(c);
        t.setSingleLine(true);
        t.setText(start == null ? "" : start);
        t.setSelectAllOnFocus(true);
        dialog(c, title).setView(t).setPositiveButton("OK", (d, w) -> done.done(t.getText().toString().trim()))
                .setNegativeButton("Abbrechen", null).show();
    }

    /** Slider with live preview; cancel calls change(start) to undo. */
    static void slider(Context c, String title, int min, int max, int step, int start, Label text, Done<Integer> change) {
        android.widget.LinearLayout box = new android.widget.LinearLayout(c);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = Math.round(20 * c.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        android.widget.TextView t = new android.widget.TextView(c);
        t.setTextSize(18);
        t.setGravity(android.view.Gravity.CENTER);
        android.widget.SeekBar sb = new android.widget.SeekBar(c);
        sb.setMax((max - min) / step);
        sb.setProgress((Math.max(min, Math.min(max, start)) - min) / step);
        t.setText(text.of(min + sb.getProgress() * step));
        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar b, int v, boolean user) { int val = min + v * step; t.setText(text.of(val)); change.done(val); }
            @Override public void onStartTrackingTouch(android.widget.SeekBar b) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar b) { }
        });
        // − / + for single steps, the slider for big moves
        android.widget.LinearLayout row = new android.widget.LinearLayout(c);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        android.widget.Button minus = new android.widget.Button(c), plus = new android.widget.Button(c);
        minus.setText("−"); plus.setText("+");
        minus.setOnClickListener(v -> sb.setProgress(Math.max(0, sb.getProgress() - 1)));
        plus.setOnClickListener(v -> sb.setProgress(Math.min(sb.getMax(), sb.getProgress() + 1)));
        int bw = Math.round(56 * c.getResources().getDisplayMetrics().density);
        row.addView(minus, new android.widget.LinearLayout.LayoutParams(bw, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));
        row.addView(sb, new android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.addView(plus, new android.widget.LinearLayout.LayoutParams(bw, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));
        box.addView(t);
        box.addView(row);
        AlertDialog d = dialog(c, title).setView(box).setPositiveButton("OK", null)
                .setNegativeButton("Abbrechen", (x, w) -> change.done(start)).create();
        // see the panel change behind it
        if (d.getWindow() != null) { d.getWindow().setDimAmount(0f); d.getWindow().setGravity(android.view.Gravity.TOP); }
        d.show();
    }

    static void number(Context c, String title, int start, Done<Integer> done) {
        EditText t = new EditText(c);
        t.setInputType(InputType.TYPE_CLASS_NUMBER);
        t.setText(String.valueOf(start));
        t.setSelectAllOnFocus(true);
        dialog(c, title).setView(t).setPositiveButton("OK", (d, w) -> {
            try { done.done(Integer.parseInt(t.getText().toString().trim())); } catch (NumberFormatException ignored) { }
        }).setNegativeButton("Abbrechen", null).show();
    }
}
