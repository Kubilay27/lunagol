package com.xerport.lunagol;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Iterator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;

/**
 * LUNAGOL — siteyi (kubilay27.github.io/lunagol) tam ekran açar ve sayfaya "LunaNative" köprüsü verir:
 *  • fetch: istekleri tarayıcı yerine Android yapar → CORS engeli yok, özel başlık (Flashscore x-fsign) gönderilebilir
 *  • notify: gol alarmı / gol bildirimleri telefonun bildirim alanına
 *  • keepScreen: ekranı açık tut
 * Arka planda KeepAlive servisi uygulamayı canlı tutar; sayfa 10 sn döngüsünü sürdürür.
 * Sayfa siteden yüklendiği için güncellemeler APK yeniden kurulmadan gelir.
 */
public class MainActivity extends Activity {
    static final String SITE = "https://kubilay27.github.io/lunagol/";
    static final String UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
    private WebView web;
    private final ExecutorService pool = Executors.newFixedThreadPool(8);

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor("#04060d"));
        getWindow().setNavigationBarColor(Color.parseColor("#04060d"));
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel a = new NotificationChannel("luna_alarm", "Gol alarmı ve goller", NotificationManager.IMPORTANCE_HIGH);
            a.enableVibration(true);
            a.setVibrationPattern(new long[]{0, 250, 120, 250, 120, 400});
            nm.createNotificationChannel(a);
            nm.createNotificationChannel(new NotificationChannel("luna_run", "Arka plan takibi", NotificationManager.IMPORTANCE_MIN));
        }
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#04060d"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " LunagolApp/2");
        web.addJavascriptInterface(new Bridge(), "LunaNative");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (u.toString().startsWith(SITE)) return false;
                startActivity(new Intent(Intent.ACTION_VIEW, u));
                return true;
            }
        });
        setContentView(web);
        web.loadUrl(SITE + "?app=2");
        try {
            Intent ka = new Intent(this, KeepAlive.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(ka); else startService(ka);
        } catch (Exception ignored) { }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(window.S&&S.open)?(closeSheet(),'1'):'0'", v -> {
            if (v == null || !v.contains("1")) moveTaskToBack(true);   // kapanmasın, arka planda takip sürsün
        });
    }

    // Arka planda da JS döngüsü çalışsın diye web.onPause()/pauseTimers() çağrılmıyor.
    @Override protected void onDestroy() { pool.shutdownNow(); super.onDestroy(); }

    static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toString("UTF-8");
    }

    class Bridge {
        @JavascriptInterface public String version() { return "2"; }

        @JavascriptInterface
        public void fetch(final int id, final String url, final String headersJson, final int timeoutMs) {
            pool.execute(() -> {
                int status = 0;
                String body = "";
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(Math.max(3000, timeoutMs));
                    c.setReadTimeout(Math.max(3000, timeoutMs));
                    c.setRequestProperty("User-Agent", UA);
                    c.setRequestProperty("Accept", "*/*");
                    c.setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8");
                    c.setRequestProperty("Accept-Encoding", "gzip");
                    JSONObject h = new JSONObject(headersJson == null || headersJson.isEmpty() ? "{}" : headersJson);
                    for (Iterator<String> it = h.keys(); it.hasNext(); ) { String k = it.next(); c.setRequestProperty(k, h.getString(k)); }
                    status = c.getResponseCode();
                    InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
                    if (in != null) {
                        if ("gzip".equalsIgnoreCase(c.getContentEncoding())) in = new GZIPInputStream(in);
                        body = readAll(in);
                    }
                } catch (Exception e) {
                    status = 0;
                    body = e.getClass().getSimpleName();
                } finally {
                    if (c != null) c.disconnect();
                }
                final String js = "window.__nf&&window.__nf(" + id + "," + status + "," + JSONObject.quote(body) + ")";
                runOnUiThread(() -> web.evaluateJavascript(js, null));
            });
        }

        @JavascriptInterface
        public void notify(final String title, final String text, final String matchId) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            Intent i = new Intent(MainActivity.this, MainActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(MainActivity.this, (title + text).hashCode(), i,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(MainActivity.this, "luna_alarm")
                    : new Notification.Builder(MainActivity.this);
            Notification n = nb.setSmallIcon(R.drawable.ic_stat_moon).setContentTitle(title).setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
                    .setColor(Color.parseColor("#ffbe5c")).setContentIntent(pi).build();
            nm.notify((title + text + System.currentTimeMillis() / 60000).hashCode(), n);
        }

        @JavascriptInterface
        public void keepScreen(final boolean on) {
            runOnUiThread(() -> {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }
    }
}
