package radio.yl3ask.ft8yl.maidenhead;

import static radio.yl3ask.ft8yl.AppContext.preferences;
/**
 * Maidenhead grid handling: lat/lon conversion and distance calculation.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Location;
import android.location.LocationManager;

import radio.yl3ask.ft8yl.R;

import java.util.List;



public class MaidenheadGrid {
    private static final String TAG = "MaidenheadGrid";
    private static final double EARTH_RADIUS = 6371393; // mean radius in m, not the equatorial radius (about 6378 km)

    // Each successive pair subdivides the previous cell in both axes.
    private static final int[] DIVISIONS = {18, 10, 24, 10, 24};
    private static final char[] BASE = {'A', '0', 'a', '0', 'a'};

    /** Canonical case for map keys. Exclude FT8 acknowledgements mistaken for locators. */
    public static String canonicalGrid(String grid) {
        if (grid == null || grid.length() < 2 || grid.length() > 10 || grid.length() % 2 != 0
                || grid.equalsIgnoreCase("RR73") || grid.equalsIgnoreCase("RR")) return null;
        char[] chars = grid.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            int pair = i / 2;
            char c = chars[i];
            if (c > 127) return null;
            if (pair == 0) c = Character.toUpperCase(c);
            else if (pair % 2 == 0) c = Character.toLowerCase(c);
            if (c < BASE[pair] || c >= BASE[pair] + DIVISIONS[pair]) return null;
            chars[i] = c;
        }
        return new String(chars);
    }

    /** South-west corner and height in degrees. Longitude spans twice the height. */
    private static final class Cell {
        double south = -90, west = -180, height = 180;

        Cell(String grid) {
            for (int pair = 0; pair < grid.length() / 2; pair++) {
                height /= DIVISIONS[pair];
                west += 2 * height * (grid.charAt(2 * pair) - BASE[pair]);
                south += height * (grid.charAt(2 * pair + 1) - BASE[pair]);
            }
        }
    }

    public static LatLng gridToLatLng(String grid) {
        String key = canonicalGrid(grid);
        if (key == null) return null;
        Cell cell = new Cell(key);
        return new LatLng(cell.south + cell.height / 2, cell.west + cell.height);
    }

    public static LatLng[] gridToPolygon(String grid) {
        String key = canonicalGrid(grid);
        if (key == null) return null;
        Cell cell = new Cell(key);
        double north = cell.south + cell.height, east = cell.west + 2 * cell.height;
        return new LatLng[]{
                new LatLng(cell.south, cell.west), new LatLng(cell.south, east),
                new LatLng(north, east), new LatLng(north, cell.west)
        };
    }

    /** Ten characters, with shorter locators obtained by taking a prefix. */
    public static String getGridSquare(LatLng location) {
        double x = (location.longitude + 180) / 2;
        double y = location.latitude + 90;
        StringBuilder grid = new StringBuilder(10);
        int scale = 1;
        for (int pair = 0; pair < DIVISIONS.length; pair++) {
            if (pair > 0) scale *= DIVISIONS[pair];
            // Keep the north pole and rounding at the east edge inside the last cell.
            int last = 18 * scale - 1;
            int column = Math.min(last, (int) (x * scale / 10));
            int row = Math.min(last, (int) (y * scale / 10));
            grid.append((char) (BASE[pair] + column % DIVISIONS[pair]));
            grid.append((char) (BASE[pair] + row % DIVISIONS[pair]));
        }
        return grid.toString();
    }

    /**
     * Compute the distance between two lat/lon points
     *
     * @param latLng1 lat/lon
     * @param latLng2 lat/lon
     * @return distance in km.
     */
    public static double getDist(LatLng latLng1, LatLng latLng2) {
        double radiansAX = Math.toRadians(latLng1.longitude); // A longitude in radians
        double radiansAY = Math.toRadians(latLng1.latitude); // A latitude in radians
        double radiansBX = Math.toRadians(latLng2.longitude); // B longitude in radians
        double radiansBY = Math.toRadians(latLng2.latitude); // B latitude in radians

        // the "cosB1cosB2cos(A1-A2)+sinB1sinB2" part of the formula gives cos of angle AOB
        double cos = Math.cos(radiansAY) * Math.cos(radiansBY) * Math.cos(radiansAX - radiansBX)
                + Math.sin(radiansAY) * Math.sin(radiansBY);
        double acos = Math.acos(Math.max(-1, Math.min(1, cos))); // arc cosine
        return EARTH_RADIUS * acos / 1000; // result in km
    }

    /**
     * Compute the distance between Maidenhead grids
     *
     * @param mGrid1 Maidenhead grid
     * @param mGrid2 Maidenhead grid 2
     * @return double distance between the two grids
     */
    public static double getDist(String mGrid1, String mGrid2) {
        LatLng latLng1 = gridToLatLng(mGrid1);
        LatLng latLng2 = gridToLatLng(mGrid2);
        if (latLng1 != null && latLng2 != null) {
            return getDist(latLng1, latLng2);
        } else {
            return 0;
        }
    }

    /**
     * Compute the distance between two grids
     *
     * @param mGrid1 grid
     * @param mGrid2 grid
     * @return distance
     */
    @SuppressLint("DefaultLocale")
    public static String getDistStr(String mGrid1, String mGrid2) {
        return formatDistance(getDist(mGrid1, mGrid2));
    }
    public static String getDistLatLngStr(LatLng latLng1,LatLng latLng2){
        return formatDistance(getDist(latLng1, latLng2));
    }

    /** Distance in the unit chosen in Settings (kilometres by default); empty for 0. */
    public static String formatDistance(double km) {
        if (km == 0) return "";
        return preferences().useMiles ? Math.round(km * 0.621371) + " mi" : Math.round(km) + " km";
    }

    /**
     * Compute the distance between two grids, shown in km in English
     *
     * @param mGrid1 grid
     * @param mGrid2 grid
     * @return distance
     */
	 
    @SuppressLint("DefaultLocale")
    public static String getDistStrEN(String mGrid1, String mGrid2) {
        return formatDistance(getDist(mGrid1, mGrid2));
    }
	

    /**
     * Get this device's lat/lon
     *
     * @param context context
     * @return lat/lon
     */
    public static LatLng getLocalLocation(Context context) {
        // get the location service
        String serviceName = Context.LOCATION_SERVICE;
        // call getSystemService() to get the LocationManager
        LocationManager locationManager = (LocationManager) context.getSystemService(serviceName);
        // choose the LocationManager provider
        //String provider = LocationManager.GPS_PROVIDER;
        // call getLastKnownLocation() to get the current location

        List<String> providers = locationManager.getProviders(true);
        Location location = null;
        for (String s : providers) {
            @SuppressLint("MissingPermission") Location l = locationManager.getLastKnownLocation(s);
            if (l == null) {
                continue;
            }
            if (location == null || l.getAccuracy() < location.getAccuracy()) {
                // Found best last known location: %s", l);
                location = l;
            }
        }

        if (location != null) {
            return new LatLng(location.getLatitude(), location.getLongitude());
        } else {
            return null;
        }
    }


    /**
     * Get this device's Maidenhead grid. Requires location permission.
     *
     * @param context context
     * @return String 6-character Maidenhead grid.
     */
    public static String getMyMaidenheadGrid(Context context) {
        LatLng latLng = getLocalLocation(context);

        if (latLng != null) {
            return getGridSquare(latLng);
        } else {
            //ToastMessage.show("Unable to get location, check location permission.");
            return "";
        }
    }
	
	public static String getMyMaidenheadGrid(Context context,int length) {
        LatLng latLng = getLocalLocation(context);
		String grid="";
		
		
        if (latLng != null) {
            grid=getGridSquare(latLng);
        } 
		grid = grid.substring(0, 
									  Math.min( length,
												grid.length()
											   )
									);
		
		return grid;
    }

    /**
     * Check whether this is a Maidenhead grid. Returns false if not.
     *
     * @param s Maidenhead grid
     * @return boolean whether it is a Maidenhead grid.
     */
    public static boolean checkMaidenhead(String s) {
        return s != null && (s.length() == 4 || s.length() == 6) && canonicalGrid(s) != null;
    }
}
