package radio.yl3ask.ft8yl.timer;

import android.util.Log;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.util.Calendar;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Listens for GPRMC/GNRMC NMEA sentences broadcast over UDP and parses GPS time and position.
 * One-shot mode: open socket -> receive first valid sentence -> close socket.
 *
 * Usage:
 *   GprmcUdpReceiver.receiveOnce(10100, 3000, new GprmcUdpReceiver.Callback() { ... });
 *
 * @author BV6LC
 */
public class GprmcUdpReceiver {
    private static final String TAG = "GprmcUdpReceiver";

    public interface Callback {
        /** Parsed OK: gpsTimeMs is GPS UTC time (ms), lat/lng in decimal degrees */
        void onSuccess(long gpsTimeMs, double lat, double lng);
        /** Timed out or parse failed */
        void onFailed(String reason);
    }

    private static final ExecutorService pool = Executors.newCachedThreadPool();

    /**
     * Listens on the UDP port in a background thread and calls back on the first valid GPRMC/GNRMC.
     * Calls onFailed if nothing valid arrives within timeoutMs.
     *
     * @param port      UDP port (usually 10100)
     * @param timeoutMs timeout in ms, 3000 recommended
     * @param callback  result callback (runs on the background thread; caller switches to the UI thread)
     * @return the open DatagramSocket; caller may close() it to cancel early
     */
    public static DatagramSocket receiveOnce(int port, int timeoutMs, Callback callback) {
        DatagramSocket socket;
        try {
            socket = new DatagramSocket(port);
        } catch (SocketException e) {
            callback.onFailed("Cannot open UDP port " + port + ": " + e.getMessage());
            return null;
        }

        final DatagramSocket finalSocket = socket;
        pool.execute(() -> {
            try {
                finalSocket.setBroadcast(true);  // required to receive UDP broadcasts
                finalSocket.setSoTimeout(timeoutMs);
                Log.d(TAG, "Listening on UDP port " + port + ", timeout=" + timeoutMs + "ms");
                byte[] buf = new byte[512];
                DatagramPacket packet = new DatagramPacket(buf, buf.length);

                long deadline = System.currentTimeMillis() + timeoutMs;
                while (System.currentTimeMillis() < deadline) {
                    finalSocket.receive(packet);
                    String data = new String(packet.getData(), 0, packet.getLength());
                    Log.d(TAG, "Packet from " + packet.getAddress() + ":" + packet.getPort()
                            + "  data: " + data.replace("\r", "\\r").replace("\n", "\\n"));

                    // a packet may contain several lines
                    for (String line : data.split("[\\r\\n]+")) {
                        ParsedGprmc result = parse(line.trim());
                        if (result != null) {
                            Log.d(TAG, "Parsed GPRMC, timeMs=" + result.timeMs
                                    + " lat=" + result.lat + " lng=" + result.lng);
                            callback.onSuccess(result.timeMs, result.lat, result.lng);
                            return;
                        }
                    }
                }
                Log.d(TAG, "Timeout: no valid GPRMC/GNRMC received");
                callback.onFailed("Timeout: no valid GPRMC/GNRMC received");

            } catch (SocketException e) {
                // close() from outside interrupts the socket: a normal cancel, not an error
                Log.d(TAG, "Socket closed (cancelled): " + e.getMessage());
                callback.onFailed("Cancelled");
            } catch (Exception e) {
                Log.w(TAG, "GPRMC receive failed: " + e.getMessage());
                callback.onFailed(e.getMessage());
            } finally {
                if (!finalSocket.isClosed()) finalSocket.close();
            }
        });

        return socket;
    }

    // ──────────────────────────────────────────────
    // Parsing
    // ──────────────────────────────────────────────

    private static class ParsedGprmc {
        long timeMs;
        double lat, lng;
    }

    /**
     * Parse one GPRMC or GNRMC line
     * Format: $GPRMC,HHMMSS.ss,A,DDMM.mmmm,N,DDDMM.mmmm,E,...,DDMMYY,...*XX
     *
     * @return parse result, or null if invalid or status is not Active
     */
    static ParsedGprmc parse(String nmea) {
        if (nmea == null || nmea.isEmpty()) return null;
        if (!nmea.startsWith("$GPRMC") && !nmea.startsWith("$GNRMC")) return null;

        // strip checksum (*XX)
        int star = nmea.indexOf('*');
        if (star > 0) nmea = nmea.substring(0, star);

        String[] f = nmea.split(",", -1);
        if (f.length < 10) return null;
        if (!"A".equals(f[2])) return null; // not Active (no valid fix)

        try {
            // time field HHMMSS.ss
            String t = f[1];
            // date field DDMMYY
            String d = f[9];
            if (t.length() < 6 || d.length() < 6) return null;

            int hh = Integer.parseInt(t.substring(0, 2));
            int mm = Integer.parseInt(t.substring(2, 4));
            int ss = Integer.parseInt(t.substring(4, 6));
            int DD = Integer.parseInt(d.substring(0, 2));
            int MM = Integer.parseInt(d.substring(2, 4));
            int YY = Integer.parseInt(d.substring(4, 6)) + 2000;

            Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            cal.set(YY, MM - 1, DD, hh, mm, ss);
            cal.set(Calendar.MILLISECOND, 0);

            // lat/lng (DDMM.mmmm -> decimal)
            double lat = nmeaToDecimal(f[3], f[4]);
            double lng = nmeaToDecimal(f[5], f[6]);

            ParsedGprmc r = new ParsedGprmc();
            r.timeMs = cal.getTimeInMillis();
            r.lat    = lat;
            r.lng    = lng;
            return r;

        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Convert NMEA DDDMM.mmmm to decimal degrees
     *
     * @param value "2503.1234" or "12130.4567"
     * @param hemi  "N"/"S"/"E"/"W"
     */
    private static double nmeaToDecimal(String value, String hemi) {
        if (value == null || value.isEmpty()) return 0.0;
        double raw = Double.parseDouble(value);
        int degrees = (int) (raw / 100);
        double minutes = raw - degrees * 100.0;
        double decimal = degrees + minutes / 60.0;
        if ("S".equals(hemi) || "W".equals(hemi)) decimal = -decimal;
        return decimal;
    }
}
