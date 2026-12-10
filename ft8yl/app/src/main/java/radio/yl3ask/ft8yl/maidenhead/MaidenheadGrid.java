package radio.yl3ask.ft8yl.maidenhead;
/**
 * Maidenhead grid handling: lat/lon conversion and distance calculation.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Location;
import android.location.LocationManager;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;

import java.util.List;

import android.os.Build;
import android.content.res.Resources;
import java.util.Locale;

import android.util.Log;

public class MaidenheadGrid {
    private static final String TAG = "MaidenheadGrid";
    private static final double EARTH_RADIUS = 6371393; // mean radius in m, not the equatorial radius (about 6378 km)

    /**
     * Compute lat/lon of a 4- or 6-character Maidenhead grid. Returns null if the grid is invalid. For 4 characters, append "ll" to take the center.
     *
     * @param grid Maidenhead grid
     * @return LatLng lat/lon, or null if the data is invalid
     */
    public static LatLng gridToLatLng(String grid) {
        if (grid==null) return null;
        if (grid.length()==0) return null;
        // GPS precision High/Ultra gives 8/10-character grids; sub-squares beyond 6 don't matter here.
        if (grid.length() > 6 && grid.length() % 2 == 0) grid = grid.substring(0, 6);
        //check that it follows the Maidenhead grid rules
        if (grid.length() != 2&&grid.length() != 4 && grid.length() != 6) {
            return null;
        }
        if (grid.equalsIgnoreCase("RR73")) return null;
        if (grid.equalsIgnoreCase("RR")) return null;
        double x=0;
        double y=0;
        double z=0;
        //latitude
        double lat=0;
        if (grid.length()==2){
            x=grid.toUpperCase().getBytes()[1]-'A'+0.5f;
        }else {
            x=grid.toUpperCase().getBytes()[1]-'A';
        }
        x*=10;

        if (grid.length()==4){
            y=grid.getBytes()[3]-'0'+0.5f;
        }else if (grid.length()==6){
            y=grid.getBytes()[3]-'0';
        }

        if (grid.length()==6){
            z=grid.toUpperCase().getBytes()[5]-'A'+0.5f;
            z=z*(1/18f);
        }
        lat=x+y+z-90;

        //longitude
        x=0;
        y=0;
        z=0;
        double lng=0;
        if (grid.length()==2){
            x=grid.toUpperCase().getBytes()[0]-'A'+0.5;
        }else {
            x=grid.toUpperCase().getBytes()[0]-'A';
        }
        x*=20;
        if (grid.length()==4){
            y=grid.getBytes()[2]-'0'+0.5;
        }else if (grid.length()==6){
            y=grid.getBytes()[2]-'0';
        }
        y*=2;
        if (grid.length()==6){
            z=grid.toUpperCase().getBytes()[4]-'A'+0.5;
            z=z*(2/18f);
        }
        lng=x+y+z-180;
        if (lat>85) lat=85;//keep within map bounds
        if (lat<-85) lat=-85;//keep within map bounds


        return new LatLng(lat,lng);


    }






    public static LatLng[] gridToPolygon(String grid) {
        if (grid.length() != 2 && grid.length() != 4 && grid.length() != 6) {
            return null;
        }
        LatLng[] latLngs = new LatLng[4];

        //latitude 1
        double x;
        double y = 0;
        double z = 0;
        double lat1;
        x = grid.toUpperCase().getBytes()[1] - 'A';
        x *= 10;
        if (grid.length() > 2) {
            y = grid.getBytes()[3] - '0';
        }
        if (grid.length() > 4) {
            z = grid.toUpperCase().getBytes()[5] - 'A';
            z = z * (1f / 18f);
        }
        lat1 = x + y + z - 90;
        if (lat1<-85.0){
            lat1=-85.0;
        }
        if (lat1>85.0){
            lat1=85.0;
        }

        //latitude 2
        x = 0;
        y = 0;
        z = 0;
        double lat2;
        if (grid.length() == 2) {
            x = grid.toUpperCase().getBytes()[1] - 'A' + 1;
        } else {
            x = grid.toUpperCase().getBytes()[1] - 'A';
        }
        x *= 10;
        if (grid.length() == 4) {
            y = grid.getBytes()[3] - '0' + 1;
        } else if (grid.length() == 6) {
            y = grid.getBytes()[3] - '0';
        }
        if (grid.length() == 6) {
            z = grid.toUpperCase().getBytes()[5] - 'A' + 1;
            z = z * (1f / 18f);
        }
        lat2 = x + y + z - 90;
        if (lat2<-85.0){
            lat2=-85.0;
        }
        if (lat2>85.0){
            lat2=85.0;
        }


        //longitude 1
        x=0;y=0;z=0;
        double lng1;
        x=grid.toUpperCase().getBytes()[0]-'A';
        x*=20;

        if (grid.length()>2){
            y=grid.getBytes()[2]-'0';
            y*=2;
        }
        if (grid.length()>4){
            z=grid.toUpperCase().getBytes()[4]-'A';
            z=z*2/18f;
        }
        lng1=x+y+z-180;

        //longitude 2
        x=0;y=0;z=0;
        double lng2;
        if (grid.length()==2){
            x=grid.toUpperCase().getBytes()[0]-'A'+1;
        }else {
            x=grid.toUpperCase().getBytes()[0]-'A';
        }
        x*=20;
        if (grid.length()==4){
            y=grid.getBytes()[2]-'0'+1;
        }else if (grid.length()==6){
            y=grid.getBytes()[2]-'0';
        }
        y*=2;
        if (grid.length()==6){
            z=grid.toUpperCase().getBytes()[4]-'A'+1;
            z=z*2/18f;
        }
        lng2=x+y+z-180;

        latLngs[0] = new LatLng(lat1,lng1);
        latLngs[1] = new LatLng(lat1,lng2);
        latLngs[2] = new LatLng(lat2,lng2);
        latLngs[3] = new LatLng(lat2,lng1);

        return latLngs;


    }

    /**
     * Compute the 6-character Maidenhead grid from a location.
     * Lat/lon in NMEA convention: west longitude and south latitude are negative. Given as double
     *
     * @param location lat/lon
     * @return String Maidenhead grid
     */
    public static String getGridSquare(LatLng location) {
        double tempNumber;//for intermediate calculations
        int index;//selects the character to output
        double _long = location.longitude;
        double _lat = location.latitude;
        StringBuilder buff = new StringBuilder();

        /*
         *	compute the first pair of characters
         */
        _long += 180;                    // start from the middle of the Pacific
        tempNumber = _long / 20;            // each field is 20 degrees wide
        index = (int) tempNumber;            // uppercase letter index
        buff.append(String.valueOf((char) (index + 'A')));  // set the first character
        _long = _long - (index * 20);            // remainder for step 2

        _lat += 90;                    //start 180 degrees from the South Pole
        tempNumber = _lat / 10;                // each field is 10 degrees high
        index = (int) tempNumber;            // uppercase letter index
        buff.append(String.valueOf((char) (index + 'A')));//set the second character
        _lat = _lat - (index * 10);            // remainder for step 2

        /*
         *	now the second pair, two digits:
         */
        tempNumber = _long / 2;                // step 1 remainder divided by 2
        index = (int) tempNumber;            // digit index
        buff.append(String.valueOf((char) (index + '0')));//set the third character
        _long = _long - (index * 2);            //remainder for step 3

        tempNumber = _lat;                // step 1 remainder divided by 1
        index = (int) tempNumber;            // digit index
        buff.append(String.valueOf((char) (index + '0')));//set the fourth character
        _lat = _lat - index;                //remainder for step 3

        /*
         *now the third pair, two lowercase letters:
         */
        tempNumber = _long / 0.083333;            //step 2 remainder divided by 0.083333
        index = (int) tempNumber;            // lowercase letter index
        buff.append(String.valueOf((char) (index + 'a')));//set the fifth character

        tempNumber = _lat / 0.0416665;            // step 2 remainder divided by 0.0416665
        index = (int) tempNumber;            // lowercase letter index
        buff.append(String.valueOf((char) (index + 'a')));//set the sixth character
		
		/*
		 * now the fourth pair, two digits:
		 */
		tempNumber = (_long % 0.083333) / 0.0083333; // finer longitude, divide by 0.0083333 deg (0.5 min per square)
		index = (int) tempNumber; // digit index
		buff.append(String.valueOf((char) (index + '0'))); // add the seventh (digit)

		tempNumber = (_lat % 0.0416665) / 0.00416665; // finer latitude, divide by 0.00416665 deg (0.25 min per square)
		index = (int) tempNumber; // digit index
		buff.append(String.valueOf((char) (index + '0'))); // // add the eighth (digit)
		
		/*
		 * now the fifth pair, two lowercase letters:
		 */
		// longitude error 92.6 m (at the equator)
		// latitude error 46.3 m (fixed, independent of latitude)
		tempNumber = (_long % 0.0083333) / 0.00083333; // even finer longitude, 0.00083333 deg per step (5 s per square)
		index = (int) tempNumber; // lowercase letter index
		buff.append(String.valueOf((char) (index + 'a'))); // add the ninth letter (lowercase)

		tempNumber = (_lat % 0.00416665) / 0.000416665; // even finer latitude, 0.000416665 deg per step (2.5 s per square)
		index = (int) tempNumber; // lowercase letter index
		buff.append(String.valueOf((char) (index + 'a'))); // add the tenth letter
		
		
		
		return buff.toString();
        //return buff.toString().substring(0, 6);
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
        double acos = Math.acos(cos); // arc cosine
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
        return GeneralVariables.useMiles ? Math.round(km * 0.621371) + " mi" : Math.round(km) + " km";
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
        if (s.length() != 4 && s.length() != 6) {
            return false;
        } else {
            if (s.equals("RR73")) {
                return false;
            }
            return Character.isAlphabetic(s.charAt(0))
                    && Character.isAlphabetic(s.charAt(1))
                    && Character.isDigit(s.charAt(2))
                    && Character.isDigit(s.charAt(3));
        }
    }





}