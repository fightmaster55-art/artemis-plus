package de.max.sessiondeck;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

// The whole deck in a WebView, plus share target and the way back from the browser login.
public class MainActivity extends Activity {
    static final String ORIGIN = "https://homeass.net";
    static final String HOST = "homeass.net";
    static final int MAX_IMAGE = 15 << 20;   // same cap as the server
    static final int REQ_FILE = 1, REQ_MIC = 2;

    WebView web;
    FrameLayout root;                        // the deck on top, the link reader hidden behind it
    String pendingShare;                     // JSON for window.deckShare, sent once the deck page has loaded
    ValueCallback<Uri[]> fileCallback;
    PermissionRequest micRequest;
    WebView reader;                          // invisible WebView that reads a shared link on the phone
    DeckStreamBridge stream;                 // PCs and streams for the Deck page (Artemis)
    static final Pattern LINK = Pattern.compile("https?://\\S+");
    // Reddit post plus comments when it is one, else the main text; title and URL first; plus up to 6 images
    // (Reddit: its image hosts; elsewhere >= 300 px), video posters first, and the video's stream link; open shadow roots included
    static final String READ_JS = "(function(){var p=document.querySelector('shreddit-post'),t;"
        + "if(p){var o=[p.innerText];document.querySelectorAll('shreddit-comment').forEach(function(c,i){var b=c.querySelector('[slot=comment]');"
        + "if(b&&i<60)o.push('- u/'+c.getAttribute('author')+': '+b.innerText)});t=o.join('\\n\\n')}"
        + "var r=p||document.querySelector('article')||document.querySelector('main')||document.body;if(!p)t=r.innerText;"
        + "var all=[];(function w(n){n.querySelectorAll('*').forEach(function(e){all.push(e);if(e.shadowRoot)w(e.shadowRoot)})})(r);"
        + "var im=[],ps=[],vd='';all.forEach(function(x){var g=x.tagName,s;"
        + "if(g==='IMG'){s=x.currentSrc||x.src||'';if(p?/^https:\\/\\/(i|preview|external-preview)\\.redd\\.it\\//.test(s):/^https:/.test(s)&&(x.naturalWidth>=300||+x.getAttribute('width')>=300))im.push(s)}"
        + "s=x.getAttribute('poster');if(s&&/^https:/.test(s))ps.push(s);"
        + "s=x.getAttribute('src')||'';if(!vd&&/^(VIDEO|SOURCE|SHREDDIT-PLAYER|SHREDDIT-PLAYER-2)$/.test(g)&&/^https:/.test(s))vd=s});"
        + "im=ps.concat(im).filter(function(s,i,a){return a.indexOf(s)===i}).slice(0,6);"
        + "return JSON.stringify({v:vd,i:im,t:document.title+'\\n'+location.href+'\\n\\n'+t.slice(0,40000)+'\\n\\n[Medien: '+im.length+' Bilder, Video '+(vd?'ja':'nein')+']'})})()";

    // deck: FLAG_SECURE only while the deck WebView shows /studio/
    private void secureFor(String url) {
        Uri u = Uri.parse(url);
        String p = u.getPath();
        if (HOST.equals(u.getHost()) && p != null && p.startsWith("/studio/")) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        root = new FrameLayout(this);
        root.addView(web);
        setContentView(root);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(s.getUserAgentString() + " SessionDeckApp/1");
        CookieManager.getInstance().setAcceptCookie(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) {
                    // passkeys do not work in a WebView: the login runs in the browser and comes back via sessiondeck://
                    if ("/auth/login".equals(u.getPath())) { openExternal(Uri.parse(ORIGIN + "/auth/login?app=1")); return true; }
                    return false;
                }
                openExternal(u);
                return true;
            }

            // deck: the studio must not show up in Recents or screenshots; set before it renders, cleared on leaving
            @Override
            public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) { secureFor(url); }

            // deck: also catches history navigation (back out of the studio, pushState inside it)
            @Override
            public void doUpdateVisitedHistory(WebView v, String url, boolean reload) { secureFor(url); }

            @Override
            public void onPageFinished(WebView v, String url) {
                CookieManager.getInstance().flush();
                if (pendingShare != null && url.startsWith(ORIGIN) && !url.contains("/auth/")) {
                    sendShare(v);
                }
            }
        });
        // WebView ignores downloads on its own; hand them to the browser (APK installs etc.)
        web.setDownloadListener((url, ua, cd, mime, len) -> openExternal(Uri.parse(url)));
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest r) {
                // only our own page may use the microphone
                if (!HOST.equals(r.getOrigin().getHost())) { r.deny(); return; }
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { r.grant(r.getResources()); return; }
                micRequest = r;
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try { startActivityForResult(p.createIntent(), REQ_FILE); }
                catch (Exception e) { fileCallback = null; return false; }
                return true;
            }
        });
        // before the first load: the listener only applies to pages loaded after it
        stream = new DeckStreamBridge(this);
        if (!stream.attach(web, ORIGIN)) stream = null;
        if (!handle(getIntent())) web.loadUrl(ORIGIN + "/");
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handle(i);
    }

    // returns true when it already loaded a page
    boolean handle(Intent i) {
        if (i == null) return false;
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null && "sessiondeck".equals(i.getData().getScheme())) {
            String code = i.getData().getQueryParameter("code");
            if (code != null && code.matches("[\\w-]{16,64}")) { web.loadUrl(ORIGIN + "/auth/app?code=" + code); return true; }
            return false;
        }
        if (!Intent.ACTION_SEND.equals(i.getAction())) return false;
        try {
            JSONObject o = new JSONObject();
            String text = i.getStringExtra(Intent.EXTRA_TEXT), subject = i.getStringExtra(Intent.EXTRA_SUBJECT);
            if (subject != null && text != null && !text.contains(subject)) text = subject + "\n" + text;
            if (text != null) o.put("text", text);
            String type = i.getType();
            Uri img = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (type != null && type.startsWith("image/") && img != null) {
                byte[] b = read(img);
                if (b == null) { Toast.makeText(this, "Bild zu groß (max. 15 MB)", Toast.LENGTH_LONG).show(); return false; }
                o.put("image", Base64.encodeToString(b, Base64.NO_WRAP));
                o.put("type", getContentResolver().getType(img) != null ? getContentResolver().getType(img) : type);
            }
            if (o.length() == 0) return false;
            Matcher m = text != null && !o.has("image") ? LINK.matcher(text) : null;
            // false: on a cold start the deck loads meanwhile, the share follows when the page is read
            if (m != null && m.find()) { readPage(o, m.group()); return false; }
            pendingShare = o.toString();
        } catch (Exception e) {
            Toast.makeText(this, "Teilen fehlgeschlagen: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        }
        deliver();
        return true;
    }

    // opens the link in an invisible WebView, waits until the page settles, takes its text; at most 20 s, then the link alone
    void readPage(JSONObject o, String url) {
        Toast.makeText(this, "Lese Seite …", Toast.LENGTH_SHORT).show();
        if (reader != null) { root.removeView(reader); reader.destroy(); }
        WebView r = reader = new WebView(this);
        r.getSettings().setJavaScriptEnabled(true);
        r.getSettings().setDomStorageEnabled(true);
        // in the window behind the deck: detached, Reddit never lazy-loads its media
        root.addView(r, 0, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        Handler h = new Handler(Looper.getMainLooper());
        boolean[] done = {false};
        Runnable grab = () -> {
            if (done[0]) return;
            done[0] = true;
            r.evaluateJavascript(READ_JS, v -> {
                try {
                    JSONObject res = new JSONObject(new JSONArray("[" + v + "]").getString(0));
                    if (res.optString("t").length() > 200) o.put("page", res.getString("t"));
                    if (!res.optString("v").isEmpty()) o.put("video", res.getString("v"));
                    if (res.optJSONArray("i") != null && res.getJSONArray("i").length() > 0) o.put("images", res.getJSONArray("i"));
                } catch (Exception ignored) {}
                root.removeView(r);
                r.destroy();
                if (reader == r) reader = null;
                pendingShare = o.toString();
                deliver();
            });
        };
        r.setWebViewClient(new WebViewClient() {
            // only web pages; app links (intent://, reddit://) would leave the app
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest q) {
                String sc = q.getUrl().getScheme();
                return !"https".equals(sc) && !"http".equals(sc);
            }

            // Reddit and co. render after load; give them 3 s after the last finished load
            @Override
            public void onPageFinished(WebView v, String u) { h.removeCallbacks(grab); h.postDelayed(grab, 3000); }
        });
        h.postDelayed(() -> grab.run(), 20000);
        r.loadUrl(url);
    }

    void deliver() {
        // deck already open: hand the share to it, a reload would drop the open terminals
        String cur = web.getUrl();
        if (cur != null && cur.startsWith(ORIGIN) && !cur.contains("/auth/") && web.getProgress() == 100) sendShare(web);
        else if (cur == null || !cur.startsWith(ORIGIN)) web.loadUrl(ORIGIN + "/");
        // else the deck is still loading or in the login: onPageFinished sends it
    }

    void sendShare(WebView v) {
        String js = "(function f(n){if(window.deckShare)deckShare(" + pendingShare + ");else if(n)setTimeout(function(){f(n-1)},250)})(40)";
        pendingShare = null;
        v.evaluateJavascript(js, null);
    }

    byte[] read(Uri u) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(u)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[64 << 10];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > MAX_IMAGE) return null;
            }
            return out.toByteArray();
        }
    }

    void openExternal(Uri u) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, u)); }
        catch (Exception e) { Toast.makeText(this, "Kein Browser gefunden", Toast.LENGTH_SHORT).show(); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_FILE && fileCallback != null) {
            Uri[] uris = WebChromeClient.FileChooserParams.parseResult(res, data);
            // multi-select pickers return ClipData without getData(); parseResult misses those
            if (uris == null && res == RESULT_OK && data != null && data.getClipData() != null) {
                android.content.ClipData c = data.getClipData();
                uris = new Uri[c.getItemCount()];
                for (int i = 0; i < uris.length; i++) uris[i] = c.getItemAt(i).getUri();
            }
            fileCallback.onReceiveValue(uris);
            fileCallback = null;
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (req != REQ_MIC || micRequest == null) return;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) micRequest.grant(micRequest.getResources());
        else micRequest.deny();
        micRequest = null;
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK && web.canGoBack()) { web.goBack(); return true; }
        return super.onKeyDown(code, e);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
        if (stream != null) stream.pause();
    }

    // a top/bottom split (SPLIT_TB) locked the Deck to portrait; once the split ends the phone may rotate again
    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode, android.content.res.Configuration c) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, c);
        if (!isInMultiWindowMode) setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (stream != null) stream.resume();
    }

    @Override
    protected void onDestroy() {
        if (stream != null) stream.destroy();
        super.onDestroy();
    }
}
