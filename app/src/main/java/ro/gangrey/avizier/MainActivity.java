package ro.gangrey.avizier;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import androidx.core.content.FileProvider;
import android.content.ContentValues;
import android.os.Environment;
import android.os.Bundle;
import android.webkit.*;
import android.print.*;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private String pendingSave;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(i, 1);
                return true;
            }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/avizier.html");
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == 1 && fileCb != null) {
            Uri u = (res == RESULT_OK && data != null) ? data.getData() : null;
            fileCb.onReceiveValue(u != null ? new Uri[]{u} : null);
            fileCb = null;
        } else if (req == 2 && res == RESULT_OK && data != null && pendingSave != null) {
            try (OutputStream o = getContentResolver().openOutputStream(data.getData())) {
                o.write(pendingSave.getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {}
            pendingSave = null;
        }
    }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }

    class Bridge {
        @JavascriptInterface public void anaf(final String cui, final String id) {
            new Thread(() -> {
                String result;
                try {
                    String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
                    HttpURLConnection c = (HttpURLConnection) new URL("https://webservicesp.anaf.ro/api/PlatitorTvaRest/v9/tva").openConnection();
                    c.setRequestMethod("POST");
                    c.setConnectTimeout(10000); c.setReadTimeout(20000);
                    c.setRequestProperty("Content-Type", "application/json");
                    c.setDoOutput(true);
                    c.getOutputStream().write(("[{\"cui\":" + Long.parseLong(cui) + ",\"data\":\"" + day + "\"}]").getBytes(StandardCharsets.UTF_8));
                    BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder(); String l;
                    while ((l = r.readLine()) != null) sb.append(l);
                    result = sb.toString();
                } catch (Exception e) { result = ""; }
                final String js = "window._anafCb(" + JSONObject.quote(id) + "," + JSONObject.quote(result) + ")";
                runOnUiThread(() -> web.evaluateJavascript(js, null));
            }).start();
        }
        @JavascriptInterface public void savePdf(String name, final int[] bytes) {
            byte[] data = new byte[bytes.length];
            for (int i = 0; i < bytes.length; i++) data[i] = (byte) bytes[i];
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            try {
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                OutputStream o = getContentResolver().openOutputStream(u);
                o.write(data); o.close();
            } catch (Exception e) {
                try {
                    File f = new File(getExternalFilesDir(null), name);
                    FileOutputStream fo = new FileOutputStream(f);
                    fo.write(data); fo.close();
                } catch (Exception ignored) {}
            }
            runOnUiThread(() -> web.evaluateJavascript(
                "alert('PDF salvat in folderul Descarcari: " + name + "')", null));
        }
        @JavascriptInterface public void sharePdf(String name, final int[] bytes) {
            byte[] data = new byte[bytes.length];
            for (int i = 0; i < bytes.length; i++) data[i] = (byte) bytes[i];
            try {
                File dir = new File(getCacheDir(), "avize");
                dir.mkdirs();
                File f = new File(dir, name);
                FileOutputStream fo = new FileOutputStream(f);
                fo.write(data); fo.close();
                Uri u = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".files", f);
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("application/pdf");
                i.putExtra(Intent.EXTRA_STREAM, u);
                i.putExtra(Intent.EXTRA_SUBJECT, name);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Trimite " + name));
            } catch (Exception e) {
                runOnUiThread(() -> web.evaluateJavascript(
                    "alert('Nu am putut trimite: " + e.getMessage().replace("'", "") + "')", null));
            }
        }
        @JavascriptInterface public void print() {
            runOnUiThread(() -> {
                PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                pm.print("Aviz", web.createPrintDocumentAdapter("Aviz"),
                    new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());
            });
        }
        @JavascriptInterface public void share(String name, String text) {
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, name);
            i.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(i, "Trimite " + name));
        }
        @JavascriptInterface public void save(String name, String text) {
            pendingSave = text;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE, name);
            startActivityForResult(i, 2);
        }
    }
}
