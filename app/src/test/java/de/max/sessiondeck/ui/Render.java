package de.max.sessiondeck.ui;

import android.view.View;

/** Lets tests of other packages use HomeUiTest's pictures in /tmp/deck-ui-render. */
public final class Render {
    private Render() { }
    public static void to(View v, String name) throws Exception { HomeUiTest.render(v, name); }
    public static void idle() { HomeUiTest.idle(); }
}
