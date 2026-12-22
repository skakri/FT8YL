package radio.yl3ask.ft8yl.grid_tracker;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.function.Predicate;

import radio.yl3ask.ft8yl.propagation.Drap;
import radio.yl3ask.ft8yl.propagation.SolarIndex;

/** NOAA SWPC products. Only the download worker writes files, the renderer can read them offline. */
class SpaceWeather {
    private static final String ROOT = "https://services.swpc.noaa.gov/";
    private final File cycle, absorption, planetary;

    SpaceWeather(File directory) {
        cycle = new File(directory, "swpc-predicted-solar-cycle.json");
        absorption = new File(directory, "swpc-drap.txt");
        planetary = new File(directory, "swpc-kp.json");
    }

    Double flux(int year, int month) {
        return parseFlux(read(cycle), year, month);
    }

    private static Double parseFlux(String data, int year, int month) {
        try {
            return SolarIndex.predictedF107(data, year, month);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    Drap drap(long now) {
        return Drap.current(read(absorption), now);
    }

    static final class Kp {
        final double value;
        final int hour;

        Kp(double value, int hour) {
            this.value = value;
            this.hour = hour;
        }

        @Override public String toString() {
            return String.format(Locale.US, "Kp %.1f (%02d UTC)%s", value, hour,
                    value >= 5 ? " storm adjustment" : "");
        }
    }

    Kp kp(long now) {
        return parseKp(read(planetary), now);
    }

    // Reject stale, future and unobserved values before applying any storm adjustment.
    static Kp parseKp(String data, long now) {
        long latest = now - 6 * 3600_000L;
        Kp latestKp = null;
        try {
            JSONArray rows = new JSONArray(data);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null || row.optInt("station_count") <= 0) continue;
                double kp = row.optDouble("Kp");
                if (!(kp >= 0 && kp <= 9)) continue;
                LocalDateTime time;
                try {
                    time = LocalDateTime.parse(row.optString("time_tag"));
                } catch (java.time.DateTimeException invalid) {
                    continue;
                }
                long stamp = time.toInstant(ZoneOffset.UTC).toEpochMilli();
                if (stamp > latest && stamp <= now) {
                    latest = stamp;
                    latestKp = new Kp(kp, time.getHour());
                }
            }
        } catch (JSONException ignored) {
            return null;
        }
        return latestKp;
    }

    boolean update() {
        boolean changed = update(absorption, "text/drap_global_frequencies.txt", 5 * 60_000L,
                text -> Drap.current(text, System.currentTimeMillis()) != null);
        LocalDateTime utc = LocalDateTime.now(ZoneOffset.UTC);
        changed |= update(cycle, "json/solar-cycle/predicted-solar-cycle.json", 24 * 3600_000L,
                text -> parseFlux(text, utc.getYear(), utc.getMonthValue()) != null);
        changed |= update(planetary, "products/noaa-planetary-k-index.json", 15 * 60_000L,
                text -> parseKp(text, System.currentTimeMillis()) != null);
        return changed;
    }

    static AuroraForecast aurora(File file) {
        return AuroraForecast.parse(read(file), System.currentTimeMillis());
    }

    static boolean updateAurora(File file) {
        return update(file, "json/ovation_aurora_latest.json", 0,
                text -> AuroraForecast.parse(text, System.currentTimeMillis()) != null);
    }

    private static boolean update(File file, String path, long lifetime, Predicate<String> valid) {
        if (Thread.currentThread().isInterrupted()) return false;
        long age = System.currentTimeMillis() - file.lastModified();
        if (age >= 0 && age < lifetime && valid.test(read(file))) return false;
        try {
            String text = download(ROOT + path, 2 * 1024 * 1024);
            if (Thread.currentThread().isInterrupted() || !valid.test(text)) return false;
            File temp = File.createTempFile("swpc", ".tmp", file.getParentFile());
            try {
                Files.write(temp.toPath(), text.getBytes(StandardCharsets.UTF_8));
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } finally {
                temp.delete();
            }
            return true;
        } catch (IOException e) {
            android.util.Log.i("SpaceWeather", path + ": " + e.getMessage());
            return false;
        }
    }

    private static String read(File file) {
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    static String download(String url, int limit) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(15_000);
        connection.setRequestProperty("User-Agent", "FT8YL");
        try (InputStream in = connection.getInputStream()) {
            if (connection.getResponseCode() != 200) throw new IOException("HTTP " + connection.getResponseCode());
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            for (int n; (n = in.read(buffer)) > 0; ) {
                if (out.size() + n > limit) throw new IOException("Weather response too large");
                out.write(buffer, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } finally {
            connection.disconnect();
        }
    }
}
