package de.max.sessiondeck.ui;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.PairingManager;

/** The parts of a PC card that Artemis' grid adapter does not know: state in words and a visible menu button. */
public final class PcCard {
    private PcCard() { }

    public static void bind(View card, ComputerDetails d) {
        TextView state = card.findViewById(R.id.deck_pc_state);
        if (state == null) return;
        DeckUi ui = new DeckUi(card.getContext());
        card.setBackground(ui.shape(ui.base, 24));
        ((TextView) card.findViewById(R.id.grid_text)).setTypeface(ui.font(R.font.figtree_semibold));
        state.setTypeface(ui.font(R.font.figtree_medium));
        ((ImageView) card.findViewById(R.id.grid_image)).setImageResource(R.drawable.deck_ic_monitor);   // same line icons as everywhere
        ((ImageView) card.findViewById(R.id.grid_image)).setImageTintList(ColorStateList.valueOf(ui.text));
        boolean online = d.state == ComputerDetails.State.ONLINE, paired = d.pairState == PairingManager.PairState.PAIRED;
        state.setText(d.state == ComputerDetails.State.UNKNOWN ? "Wird gesucht …" : !online ? "Offline" : !paired ? "Noch nicht gekoppelt" : d.runningGameId != 0 ? "Online, Stream läuft" : "Online");
        state.setTextColor(online ? (paired ? ui.ok : ui.accent) : ui.sub);
        View more = card.findViewById(R.id.deck_pc_more);
        more.setBackground(ui.button(ui.s0, 24));
        more.setOnClickListener(v -> ((Activity) card.getContext()).openContextMenu(card));
    }
}
