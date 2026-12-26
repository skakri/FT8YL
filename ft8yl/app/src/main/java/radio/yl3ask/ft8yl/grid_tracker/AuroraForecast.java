package radio.yl3ask.ft8yl.grid_tracker;

import android.util.JsonReader;

import java.io.IOException;
import java.io.StringReader;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Arrays;
import java.util.concurrent.CancellationException;

import radio.yl3ask.ft8yl.map.AzimuthalProjection;

/** NOAA SWPC OVATION. Geographic degrees, independent of the F2 path model. */
final class AuroraForecast {
    private static final int LATITUDES = 181;
    private final byte[] grid;
    final Instant forecast;
    final long expires;

    private AuroraForecast(byte[] grid, Instant observation, Instant forecast) {
        this.grid = grid;
        this.forecast = forecast;
        expires = Math.min(observation.plusSeconds(90 * 60).toEpochMilli(),
                forecast.plusSeconds(15 * 60).toEpochMilli());
    }

    static AuroraForecast parse(String text, long now) {
        if (text.isEmpty()) return null;
        // Stream the triples instead of allocating 65,160 nested JSON arrays.
        try (JsonReader in = new JsonReader(new StringReader(text))) {
            Instant observation = null, forecast = null;
            byte[] grid = new byte[360 * LATITUDES];
            Arrays.fill(grid, (byte) -1);
            int count = 0;
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "Observation Time":
                        observation = Instant.parse(in.nextString());
                        break;
                    case "Forecast Time":
                        forecast = Instant.parse(in.nextString());
                        break;
                    case "coordinates":
                        in.beginArray();
                        while (in.hasNext()) {
                            if ((count & 1023) == 0 && Thread.currentThread().isInterrupted())
                                throw new CancellationException();
                            in.beginArray();
                            int lon = in.nextInt(), lat = in.nextInt(), value = in.nextInt();
                            in.endArray();
                            if (lon < 0 || lon >= 360 || lat < -90 || lat > 90 || value < 0 || value > 100)
                                return null;
                            int index = lon * LATITUDES + lat + 90;
                            if (grid[index] != -1) return null;
                            // NOAA has false aurora on both edges of the southern half: the equator and the pole.
                            grid[index] = (byte) (Math.abs(lat) > 10 ? value : 0);
                            count++;
                        }
                        in.endArray();
                        break;
                    default:
                        in.skipValue();
                }
            }
            in.endObject();
            if (count != grid.length || observation == null || forecast == null
                    || observation.toEpochMilli() > now || forecast.isBefore(observation)) return null;
            // The row at 89 south is sound, so it stands in for the pole.
            for (int i = 0; i < grid.length; i += LATITUDES) grid[i] = grid[i + 1];
            // OVATION lead times can exceed an hour. Freshness is bounded by the
            // observation age even when the forecast is still in the future.
            AuroraForecast model = new AuroraForecast(grid, observation, forecast);
            return now < model.expires ? model : null;
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (IOException | IllegalStateException | NumberFormatException | DateTimeException | ArithmeticException badData) {
            return null;
        }
    }

    double intensity(double lat, double lon) {
        double x = lon < 0 ? lon + 360 : lon;
        int west = (int) x % 360, south = Math.min(179, (int) (lat + 90));
        int a = west * LATITUDES + south, b = (west + 1) % 360 * LATITUDES + south;
        double dx = x - Math.floor(x), dy = lat + 90 - south;
        return (grid[a] + dy * (grid[a + 1] - grid[a])) * (1 - dx)
                + (grid[b] + dy * (grid[b + 1] - grid[b])) * dx;
    }

    int[] render(AzimuthalProjection projection, int size) {
        int[] pixels = new int[size * size];
        double[] point = new double[2];
        double cell = 2 * AzimuthalProjection.RIM_KM / size;
        for (int row = 0; row < size; row++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            double y = (size / 2.0 - row - 0.5) * cell;
            for (int col = 0; col < size; col++) {
                double x = (col + 0.5 - size / 2.0) * cell;
                if (!projection.inverse(x, y, point)) continue;
                double value = intensity(point[0], point[1]);
                // Pink, distinct from the green and amber radio layer and the blue grid squares.
                int alpha = (int) Math.min(170, value * 170 / 65);
                pixels[row * size + col] = alpha == 0 ? 0 : (alpha << 24) | 0xd063f3;
            }
        }
        return pixels;
    }
}
