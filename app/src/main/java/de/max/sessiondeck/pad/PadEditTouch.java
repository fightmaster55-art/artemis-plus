package de.max.sessiondeck.pad;

import android.view.MotionEvent;

/** Edit mode: tap selects, drag moves, drag at the lower right corner resizes; everything snaps to the grid. */
final class PadEditTouch {
    private final PadView v;
    private PadModel.Element target;
    private boolean resize, moved, wasSelected;
    private float startX, startY;
    private int ox, oy, ow, oh;

    PadEditTouch(PadView v) { this.v = v; }

    void onTouch(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float cx = v.cx(ev.getX()), cy = v.cy(ev.getY());
                PadModel.Element sel = v.selected;
                // the handle sits on the selected element's corner and may stick out of it
                if (sel != null && Math.hypot(cx - (sel.x + sel.w), cy - (sel.y + sel.h)) < 1.0) { target = sel; resize = true; }
                else { target = v.profile.at(cx, cy); resize = false; }
                wasSelected = target != null && target == sel;
                v.selected = target;
                moved = false;
                startX = ev.getX(); startY = ev.getY();
                if (target != null) { ox = target.x; oy = target.y; ow = target.w; oh = target.h; }
                v.invalidate();
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                if (target == null) return;
                int dx = Math.round((ev.getX() - startX) / v.cell), dy = Math.round((ev.getY() - startY) / v.cell);
                if (dx == 0 && dy == 0 && !moved) return;
                moved = true;
                PadModel.Profile p = v.profile;
                if (resize) {
                    target.w = Math.max(1, Math.min(p.cols - target.x, ow + dx));
                    target.h = Math.max(1, Math.min(p.rows - target.y, oh + dy));
                } else {
                    target.x = Math.max(0, Math.min(p.cols - target.w, ox + dx));
                    target.y = Math.max(0, Math.min(p.rows - target.h, oy + dy));
                }
                v.invalidate();
                break;
            }
            case MotionEvent.ACTION_UP:
                if (target != null && moved) v.host.editChanged();
                else v.host.editTap(target, wasSelected);
                target = null;
                break;
            case MotionEvent.ACTION_CANCEL:
                if (target != null) { target.x = ox; target.y = oy; target.w = ow; target.h = oh; }
                target = null;
                v.invalidate();
                break;
        }
    }
}
