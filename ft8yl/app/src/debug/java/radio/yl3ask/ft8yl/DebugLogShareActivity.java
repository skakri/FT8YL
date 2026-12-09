package radio.yl3ask.ft8yl;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Debug builds only: joins the persisted logcat files (oldest first) and opens the share sheet. */
public class DebugLogShareActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            File source = new File(getNoBackupFilesDir(), "debug-logs");
            File outDir = new File(getCacheDir(), "debug-logs");
            if (!outDir.isDirectory() && !outDir.mkdirs()) throw new IOException("no cache directory");
            File out = new File(outDir, "ft8yl-debug-log.txt");
            byte[] buffer = new byte[64 * 1024];
            try (OutputStream stream = new FileOutputStream(out)) {
                for (int i = 3; i >= 0; i--) {
                    File part = new File(source, "logcat." + i + ".txt");
                    if (!part.isFile()) continue;
                    try (InputStream in = new FileInputStream(part)) {
                        for (int n; (n = in.read(buffer)) > 0; ) stream.write(buffer, 0, n);
                    }
                }
            }
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", out);
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, "FT8YL debug log")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Share FT8YL debug log"));
        } catch (IOException | RuntimeException error) {
            Toast.makeText(this, "Could not export the log: " + error.getMessage(), Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
