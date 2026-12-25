package it.taxiconti.app;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.WebResourceResponse;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.provider.MediaStore;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.HashMap;
import java.util.Map;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;

/**
 * Taxi Km / Taxi Map: apre la web app (indirizzo in app/build.gradle, APP_URL) a tutto schermo.
 * Grafica e funzioni stanno nella web app: per aggiornarle NON serve rifare l'APK.
 */
public class MainActivity extends Activity {

    private static final int REQ_LOCATION = 7;
    private static final String[] LOCATION_PERMS = {
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};

    private WebView web;
    private String host;

    // Copia della mappa dentro l'APK (funziona senza internet)
    private static final String OFFLINE_HOST = "appassets.androidplatform.net";
    private static final String OFFLINE_URL = "https://" + OFFLINE_HOST + "/assets/mappa/index.html";
    private WebViewAssetLoader assetLoader;
    private final Map<String, FileChannel> channels = new HashMap<>();
    private final Map<String, Long> starts = new HashMap<>();
    private final Map<String, Long> lengths = new HashMap<>();

    // Richiesta di posizione della pagina, in attesa della risposta dell'utente
    private String pendingGeoOrigin;
    private GeolocationPermissions.Callback pendingGeoCallback;

    // GPS letto direttamente dall'APK (Taxi Map): più affidabile della posizione del browser sulle radio Android
    private LocationManager lm;
    private boolean gpsWanted = false;
    private boolean gpsRunning = false;
    private boolean askedSettings = false;
    private String geoScript;
    private final LocationListener gpsListener = new LocationListener() {
        @Override public void onLocationChanged(Location l) { pushLocation(l); }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onProviderDisabled(String p) { }
        @Override public void onStatusChanged(String p, int st, Bundle b) { }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        host = Uri.parse(BuildConfig.APP_URL).getHost();
        web = new WebView(this);
        web.setBackgroundColor(0xFF0F1115);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);   // qui resta salvato il collegamento del tablet
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setTextZoom(100);
        // Permette i link che aprono una "nuova finestra" (es. tasto Naviga → Google Maps)
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(true);

        web.setWebChromeClient(new WebChromeClient() {

            // Posizione GPS: si risponde alla pagina SOLO dopo che l'utente ha scelto
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (hasLocation()) {
                    cb.invoke(origin, true, true);
                } else {
                    pendingGeoOrigin = origin;
                    pendingGeoCallback = cb;
                    requestPermissions(LOCATION_PERMS, REQ_LOCATION);
                }
            }

            // window.open / target="_blank": si legge l'indirizzo e lo si apre nell'app giusta
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                WebView tmp = new WebView(MainActivity.this);
                tmp.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                        handleUrl(r.getUrl().toString(), true);
                        v.destroy();
                        return true;
                    }
                });
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(tmp);
                resultMsg.sendToTarget();
                return true;
            }
        });

        assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return handleUrl(r.getUrl().toString(), false);
            }

            // File dentro l'APK (pagina offline della mappa)
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return assetLoader.shouldInterceptRequest(r.getUrl());
            }

            // Senza internet all'avvio: Taxi Map usa la copia dentro l'APK, Taxi Km mostra "Riprova"
            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (!r.isForMainFrame()) return;
                String failed = r.getUrl().toString();
                if (BuildConfig.ALLOW_EXTERNAL && hasAsset("mappa/index.html") && !failed.startsWith(OFFLINE_URL)) {
                    v.loadUrl(OFFLINE_URL);
                } else {
                    showOffline();
                }
            }

            // Riserva per WebView vecchie: inserisce lo script GPS appena la pagina parte
            @Override
            public void onPageStarted(WebView v, String url, Bitmap favicon) {
                if (geoScript != null && !docStartSupported()) v.evaluateJavascript(geoScript, null);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (geoScript != null && !docStartSupported()) v.evaluateJavascript(geoScript, null);
            }
        });

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");

        // Taxi Map: il sito riceve la posizione dal GPS vero del tablet
        if (BuildConfig.ALLOW_EXTERNAL) {
            lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            geoScript = readAsset("native-geo.js");
            web.addJavascriptInterface(new GeoBridge(), "AndroidGeo");
            web.addJavascriptInterface(new MapBridge(), "AndroidMap");
            if (geoScript != null && docStartSupported()) {
                try {
                    WebViewCompat.addDocumentStartJavaScript(web, geoScript, Collections.singleton("*"));
                } catch (Exception ignored) { }
            }
        }

        // Taxi Map: chiede subito il permesso posizione, così la mappa è pronta
        if (BuildConfig.ALLOW_EXTERNAL && !hasLocation()) {
            requestPermissions(LOCATION_PERMS, REQ_LOCATION);
        }

        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl(BuildConfig.APP_URL);
    }

    private boolean hasLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_LOCATION) return;
        boolean ok = hasLocation();
        if (ok && gpsWanted) startGps();
        if (!ok && gpsWanted) sendGeoError(1, "Permesso posizione negato");
        if (pendingGeoCallback != null) {
            pendingGeoCallback.invoke(pendingGeoOrigin, ok, ok);
            pendingGeoCallback = null;
            pendingGeoOrigin = null;
        } else if (ok) {
            web.reload();   // la mappa riprova a leggere la posizione
        }
    }

    /**
     * Decide dove aprire un indirizzo.
     * @return true se l'indirizzo è stato gestito fuori dalla WebView
     */
    private boolean handleUrl(String url, boolean fromNewWindow) {
        Uri u = Uri.parse(url);
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
        String h = u.getHost();

        // Pagine dell'app: restano dentro (se arrivano da una "nuova finestra", le apriamo qui)
        if (h != null && (h.equals(host) || h.equals(OFFLINE_HOST)) && (scheme.equals("https") || scheme.equals("http"))) {
            if (fromNewWindow) web.loadUrl(url);
            return false;
        }

        // Taxi Km: nessun altro sito o app si apre
        if (!BuildConfig.ALLOW_EXTERNAL) return true;

        try {
            if (scheme.equals("intent")) {
                // Link "intent://" (usati da Google Maps per il navigatore)
                Intent i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.setComponent(null);
                i.setSelector(null);
                try {
                    startActivity(i);
                } catch (Exception notInstalled) {
                    String fallback = i.getStringExtra("browser_fallback_url");
                    if (fallback == null) throw notInstalled;
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fallback)));
                }
                return true;
            }
            // geo:, google.navigation:, waze://, tel:, https://maps.google..., ecc.
            Intent i = new Intent(Intent.ACTION_VIEW, u);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Nessuna app per aprire questo link", Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private boolean docStartSupported() {
        try { return WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT); }
        catch (Exception e) { return false; }
    }

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    /** Accende il GPS (chiamato dal sito tramite lo script) */
    private void startGps() {
        gpsWanted = true;
        if (lm == null || gpsRunning) return;
        if (!hasLocation()) { requestPermissions(LOCATION_PERMS, REQ_LOCATION); return; }

        boolean gpsOn = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        boolean netOn = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        if (!gpsOn && !netOn) {
            sendGeoError(2, "Posizione del tablet disattivata");
            if (!askedSettings) {
                askedSettings = true;
                Toast.makeText(this, "Attiva la Posizione del tablet", Toast.LENGTH_LONG).show();
                try { startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); } catch (Exception ignored) { }
            }
            return;
        }
        try {
            if (gpsOn) lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, gpsListener, Looper.getMainLooper());
            if (netOn) lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000, 0, gpsListener, Looper.getMainLooper());
            gpsRunning = true;
            // Ultima posizione nota: la mappa parte subito invece di aspettare il primo segnale
            Location best = null;
            for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            if (best != null && System.currentTimeMillis() - best.getTime() < 2 * 60 * 1000) pushLocation(best);
        } catch (SecurityException e) {
            sendGeoError(1, "Permesso posizione negato");
        }
    }

    private void stopGps() {
        if (lm != null && gpsRunning) {
            try { lm.removeUpdates(gpsListener); } catch (Exception ignored) { }
        }
        gpsRunning = false;
    }

    private void pushLocation(Location l) {
        String js = String.format(Locale.US,
                "window.__nativeGeo&&window.__nativeGeo({lat:%.7f,lng:%.7f,acc:%.1f,alt:%s,speed:%s,heading:%s,ts:%d})",
                l.getLatitude(), l.getLongitude(), l.hasAccuracy() ? l.getAccuracy() : 50f,
                l.hasAltitude() ? String.format(Locale.US, "%.1f", l.getAltitude()) : "null",
                l.hasSpeed() ? String.format(Locale.US, "%.2f", l.getSpeed()) : "null",
                l.hasBearing() ? String.format(Locale.US, "%.1f", l.getBearing()) : "null",
                System.currentTimeMillis());
        web.evaluateJavascript(js, null);
    }

    private void sendGeoError(int code, String msg) {
        web.evaluateJavascript("window.__nativeGeoError&&window.__nativeGeoError(" + code + ",'" + msg.replace("'", " ") + "')", null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (gpsWanted) startGps();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopGps();   // risparmia batteria quando l'app non è in primo piano
    }

    @Override
    protected void onDestroy() {
        stopGps();
        super.onDestroy();
    }

    private boolean hasAsset(String name) {
        try (AssetFileDescriptor fd = getAssets().openFd(name)) {
            return fd.getLength() > 0;
        } catch (Exception e) {
            try (InputStream in = getAssets().open(name)) { return true; } catch (Exception e2) { return false; }
        }
    }

    /** Legge un pezzo di un file della mappa dentro l'APK (deve essere non compresso) */
    private String readAssetRange(String name, long offset, int length) {
        try {
            FileChannel ch;
            long start;
            synchronized (channels) {
                ch = channels.get(name);
                if (ch == null) {
                    AssetFileDescriptor fd = getAssets().openFd(name);
                    ch = new FileInputStream(fd.getFileDescriptor()).getChannel();
                    channels.put(name, ch);
                    starts.put(name, fd.getStartOffset());
                    lengths.put(name, fd.getLength());
                }
                start = starts.get(name);
                // mai oltre la fine del file (dopo ci sono gli altri file dell'APK)
                long size = lengths.get(name);
                if (offset >= size) return "";
                if (offset + length > size) length = (int) (size - offset);
            }
            ByteBuffer buf = ByteBuffer.allocate(length);
            long p = start + offset;
            while (buf.hasRemaining()) {
                int n = ch.read(buf, p + buf.position());
                if (n <= 0) break;
            }
            return Base64.encodeToString(buf.array(), 0, buf.position(), Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    /** window.AndroidMap: la pagina legge la mappa offline e le preferenziali dall'APK */
    public class MapBridge {
        @JavascriptInterface
        public boolean has(String name) { return hasAsset(name); }

        @JavascriptInterface
        public String read(String name, double offset, double length) {
            return readAssetRange(name, (long) offset, (int) length);
        }
    }

    /** Chiamato dallo script del sito */
    public class GeoBridge {
        @JavascriptInterface
        public void start() {
            runOnUiThread(MainActivity.this::startGps);
        }
    }

    private void showOffline() {
        String html = "<html><body style='margin:0;background:#0f1115;color:#f2f3f5;font-family:sans-serif;"
                + "display:flex;align-items:center;justify-content:center;height:100vh;text-align:center'>"
                + "<div><div style='font-size:26px;font-weight:800;margin-bottom:12px'>Nessuna connessione</div>"
                + "<div style='color:#9aa1ad;margin-bottom:28px'>Controlla internet e riprova.</div>"
                + "<button onclick=\"location.href='" + BuildConfig.APP_URL + "'\" style='background:#ffc629;color:#1a1400;"
                + "border:0;border-radius:14px;font-size:22px;font-weight:800;padding:18px 44px'>Riprova</button>"
                + "</div></body></html>";
        web.loadDataWithBaseURL(BuildConfig.APP_URL, html, "text/html", "utf-8", null);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    // Tasto Indietro: chiude le finestre dell'app, oppure torna alla pagina precedente
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.onAndroidBack ? window.onAndroidBack() : false", value -> {
            if (!"true".equals(value) && web.canGoBack()) web.goBack();
        });
    }

    /** Funzioni chiamabili dalla pagina (window.AndroidBridge) */
    public class Bridge {
        /** Salva l'export Excel (CSV) nella cartella Download */
        @JavascriptInterface
        public boolean saveFile(String name, String content) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return false;
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    out.write(content.getBytes(StandardCharsets.UTF_8));
                }
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }
}
