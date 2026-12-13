package it.taxiconti.app;

import android.app.Activity;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Taxi Km: apre la web app (indirizzo in app/build.gradle, APP_URL) a tutto schermo.
 * Grafica e funzioni stanno nella web app: per aggiornarle NON serve rifare l'APK.
 */
public class MainActivity extends Activity {

    private WebView web;
    private String host;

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
        s.setTextZoom(100);

        web.setWebChromeClient(new WebChromeClient());   // serve per le finestre di conferma
        web.setWebViewClient(new WebViewClient() {
            // Si resta sempre dentro l'app: nessun altro sito si può aprire
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String h = r.getUrl().getHost();
                return h == null || !h.equals(host);
            }

            // Senza internet all'avvio: pagina semplice con tasto Riprova
            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) showOffline();
            }
        });

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl(BuildConfig.APP_URL);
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

    // Tasto Indietro: chiude le finestre dell'app; non esce per sbaglio
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.onAndroidBack ? window.onAndroidBack() : false", value -> { });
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
