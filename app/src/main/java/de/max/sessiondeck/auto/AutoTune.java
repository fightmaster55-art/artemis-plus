package de.max.sessiondeck.auto;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaCodecInfo;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.widget.Toast;

import com.limelight.Game;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.video.MediaCodecDecoderRenderer;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.profiles.ProfilesManager;
import com.limelight.utils.TrafficStatsHelper;

import java.util.Locale;

/**
 * Automatic stream settings: plans the start from what earlier streams on this kind of network could hold
 * ({@link StartPlan}) and keeps adjusting the bitrate while streaming ({@link BitrateGovernor}).
 * The live part needs a host with the /bitrate request (Rubylight, Vibepollo, Vibeshine, Foundation Sunshine);
 * on others (Sunshine, Apollo) only the start is tuned, from stream to stream.
 */
public final class AutoTune {
    public static final String PREF = "deck_auto_tune";      // off | bitrate | full
    static final String STORE = "deck_auto_tune_learned";    // "<pc uuid>|<network>" -> kbps as in Artemis' setting
    static final int CLAIM_TRIES = 4;

    final Game game;
    final PreferenceConfiguration prefs;
    final String mode, key;
    final int ceilingKbps;           // the user's setting for this network
    final StartPlan plan;
    final boolean active;

    // worker thread only
    HandlerThread thread;
    Handler worker;
    MediaCodecDecoderRenderer decoder;
    NvHTTP http;
    BitrateGovernor governor;
    long[] lastStats;
    long lastRx = -1, lastTick;
    int claimTries, seconds, poorSeconds;
    long nextTryAt;

    volatile boolean poor, enabled = true, live, unsupported;
    volatile int liveKbps;           // encoder bitrate the host confirmed

    /** Call right after the preferences were read: changes {@code prefs} to the planned start. */
    public AutoTune(Game game, PreferenceConfiguration prefs) {
        this.game = game;
        this.prefs = prefs;
        mode = ProfilesManager.getInstance().getOverlayingSharedPreferences(game).getString(PREF, "full");
        active = !"off".equals(mode);
        key = game.getIntent().getStringExtra(Game.EXTRA_PC_UUID) + "|" + network(game);
        ConnectivityManager cm = (ConnectivityManager) game.getSystemService(Context.CONNECTIVITY_SERVICE);
        ceilingKbps = cm.isActiveNetworkMetered() ? prefs.meteredBitrate : prefs.bitrate;
        // on an external display Game takes the display's own mode, and 3D needs the configured size
        boolean resize = "full".equals(mode) && prefs.renderMode == 0 && game.getIntent().getIntExtra(Game.EXTRA_DISPLAY_ID, 0) == 0;
        int learned = active ? store().getInt(key, 0) : 0;
        plan = StartPlan.of(prefs.width, prefs.height, prefs.fps, ceilingKbps, learned, codec(prefs), autoCodec(prefs), resize);
        if (!active) return;
        prefs.width = plan.width;
        prefs.height = plan.height;
        prefs.fps = plan.fps;
        prefs.bitrate = prefs.meteredBitrate = plan.kbps;
        LimeLog.info("AutoTune: " + key + " start " + plan.width + "x" + plan.height + "@" + plan.fps + " " + plan.kbps
                + " kbps (setting " + ceilingKbps + ", learned " + learned + ")");
        if (plan.reduced) Toast.makeText(game, game.getString(R.string.deck_auto_reduced, plan.width, plan.height,
                Math.round(plan.fps), plan.kbps / 1000f), Toast.LENGTH_LONG).show();
    }

    static boolean autoCodec(PreferenceConfiguration p) { return p.videoFormat == PreferenceConfiguration.FormatOption.AUTO; }

    static StartPlan.Codec codec(PreferenceConfiguration p) {
        switch (p.videoFormat) {
            case FORCE_AV1: return StartPlan.Codec.AV1;
            case FORCE_H264: return StartPlan.Codec.H264;
            default: return StartPlan.Codec.HEVC;
        }
    }

    SharedPreferences store() { return game.getSharedPreferences(STORE, Context.MODE_PRIVATE); }

    /** wifi, cell or eth, "+vpn" when tunnelled: at home without VPN and away with it are different lines. */
    static String network(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return "net";
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkCapabilities n = cm.getNetworkCapabilities(cm.getActiveNetwork());
        if (n == null) return "net";
        String t = n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "cell"
                : n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi"
                : n.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "eth" : "net";
        return n.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? t + "+vpn" : t;
    }

    /** Call after MediaCodecHelper.initialize() and before the decoder is made. Only a hardware AV1 decoder counts. */
    public void chooseCodec() {
        if (!active || !plan.preferAv1) return;
        MediaCodecInfo d = MediaCodecHelper.findProbableSafeDecoder("video/av01", -1);
        if (d == null || !MediaCodecHelper.isDecoderWhitelistedForAv1(d)) return;
        // HEVC and H.264 stay on offer, so a PC that cannot encode AV1 still answers with those
        prefs.videoFormat = PreferenceConfiguration.FormatOption.FORCE_AV1;
        LimeLog.info("AutoTune: offering AV1 for " + plan.kbps + " kbps");
    }

    /** The stream runs. */
    public void start(MediaCodecDecoderRenderer decoder, NvHTTP http) {
        if (!active || thread != null) return;
        this.decoder = decoder;
        this.http = http;
        thread = new HandlerThread("AutoTune", Process.THREAD_PRIORITY_BACKGROUND);
        thread.start();
        worker = new Handler(thread.getLooper());
        worker.post(this::begin);
    }

    public void poorConnection(boolean poor) { this.poor = poor; }

    void begin() {
        StartPlan.Codec c = codec(prefs);
        int format = decoder.getActiveVideoFormat();
        if ((format & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) c = StartPlan.Codec.AV1;
        else if ((format & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) c = StartPlan.Codec.HEVC;
        else if ((format & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) c = StartPlan.Codec.H264;
        governor = new BitrateGovernor(encoder(ceilingKbps), encoder(plan.kbps),
                StartPlan.minimumKbps(plan.width, plan.height, plan.fps, c) / 2, plan.fps, SystemClock.uptimeMillis());
        governor.baseRtt(rtt());
        lastTick = SystemClock.uptimeMillis();
        worker.postDelayed(this::tick, 1000);
    }

    static int encoder(int settingKbps) { return Math.round(settingKbps * StartPlan.ENCODER_SHARE); }
    static int setting(int encoderKbps) { return Math.round(encoderKbps / StartPlan.ENCODER_SHARE); }

    static float rtt() { long r = MoonBridge.getEstimatedRttInfo(); return r == -1 ? -1 : r >>> 32; }

    void tick() {
        try { step(SystemClock.uptimeMillis()); }
        catch (RuntimeException e) { LimeLog.warning("AutoTune: " + e); }
        worker.postDelayed(this::tick, 1000);
    }

    void step(long now) {
        BitrateGovernor.Sample s = measure(now);
        if (s.frames > 0) {
            seconds++;
            if (s.poorWarning || s.lost >= BitrateGovernor.MIN_LOST && s.lost * 100 >= s.frames * 3) poorSeconds++;
        }
        if (!enabled || unsupported || now < nextTryAt) return;
        if (!live) {                       // first request repeats the start rate: it shows whether this host can do it
            int want = governor.current(), got = request(want);
            if (got > 0) {
                governor.applied(want, got, SystemClock.uptimeMillis());
                live = true;
                LimeLog.info("AutoTune: host adjusts the running stream, " + got + " kbps");
            } else if (++claimTries >= CLAIM_TRIES) {
                unsupported = true;
                LimeLog.info("AutoTune: host cannot change a running stream, only the next start is tuned");
            } else nextTryAt = now + 5000L * claimTries;
            return;
        }
        int want = governor.sample(s);
        if (want <= 0) return;
        int from = governor.current(), got = request(want);
        if (got > 0) {
            governor.applied(want, got, SystemClock.uptimeMillis());
            LimeLog.info("AutoTune: " + from + " -> " + got + " kbps, " + governor.reason());
        } else nextTryAt = now + 5000;
    }

    BitrateGovernor.Sample measure(long now) {
        BitrateGovernor.Sample s = new BitrateGovernor.Sample();
        s.nowMs = now;
        s.poorWarning = poor;
        s.rttMs = rtt();
        long[] st = decoder.deckStats();
        if (st != null) {
            if (lastStats != null) {
                s.frames = (int) (st[0] - lastStats[0]);
                s.lost = (int) (st[1] - lastStats[1]);
                long received = st[2] - lastStats[2];
                if (received > 0) s.decodeMs = (st[3] - lastStats[3]) / (float) received;
            }
            lastStats = st;
        }
        long rx = TrafficStatsHelper.getPackageRxBytes(Process.myUid());
        if (rx >= 0 && lastRx >= 0 && now > lastTick) s.receivedKbps = (rx - lastRx) * 8f / (now - lastTick);
        lastRx = rx;
        lastTick = now;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            s.thermal = ((PowerManager) game.getSystemService(Context.POWER_SERVICE)).getCurrentThermalStatus();
        return s;
    }

    // Encoder bitrate the host now uses, 0 if it did not answer the request.
    int request(int kbps) {
        if (http == null) return 0;
        try {
            int got = http.deckSetBitrate(kbps);
            if (got > 0) liveKbps = got;
            return got;
        } catch (Exception e) {
            LimeLog.warning("AutoTune: /bitrate failed: " + e);
            return 0;
        }
    }

    /** For this stream only; off means back to the bitrate from the settings. */
    public void toggle() {
        if (!live) return;
        enabled = !enabled;
        worker.post(() -> {
            int want = enabled ? governor.current() : governor.ceiling(), got = request(want);
            if (got > 0) governor.applied(want, got, SystemClock.uptimeMillis());
        });
    }

    /** Whether this host lets the bitrate change while streaming. */
    public boolean canToggle() { return live; }
    public boolean isOn() { return live && enabled; }

    /** Menu label, e.g. "Auto · 18 Mbit/s". Null when automatic tuning is off in the settings. */
    public String label() {
        if (!active) return null;
        if (unsupported) return game.getString(R.string.deck_auto_start_only);
        if (!live) return game.getString(R.string.deck_auto_waiting);
        return game.getString(enabled ? R.string.deck_auto_on : R.string.deck_auto_off, mbit(liveKbps));
    }

    static String mbit(int kbps) { return String.format(Locale.getDefault(), kbps < 10_000 ? "%.1f" : "%.0f", kbps / 1000f); }

    /** The stream ended: remember what this line can carry. */
    public void stop() {
        if (thread == null) return;
        worker.removeCallbacksAndMessages(null);
        worker.post(() -> {
            int learned = !enabled || governor == null ? 0
                    : live ? setting(governor.learned())
                    : unsupported ? StartPlan.learnFromFixed(plan.kbps, seconds, poorSeconds) : 0;
            if (learned > 0) store().edit().putInt(key, Math.min(ceilingKbps, learned)).apply();
            LimeLog.info("AutoTune: learned " + learned + " kbps for " + key + " after " + seconds + " s");
        });
        thread.quitSafely();
        thread = null;
    }
}
