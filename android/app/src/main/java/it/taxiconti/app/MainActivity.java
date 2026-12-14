package it.taxiconti.app;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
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

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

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

    // Richiesta di posizione della pagina, in attesa della risposta dell'utente
    private String pendingGeoOrigin;
    private GeolocationPermissions.Callback pendingGeoCallback;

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

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return handleUrl(r.getUrl().toString(), false);
            }

            // Senza internet all'avvio: pagina semplice con tasto Riprova
            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) showOffline();
            }
        });

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");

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
        if (h != null && h.equals(host) && (scheme.equals("https") || scheme.equals("http"))) {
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
