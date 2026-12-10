package radio.yl3ask.ft8yl;

import android.Manifest;
import android.app.Activity;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import android.util.Log;

import java.util.ArrayList;
import java.util.List;



public class PermissionManager {
	private static final String TAG = "[PermissionManager]";
	
    private static final int PERMISSION_REQUEST_CODE = 1001;

    private Activity activity;
    private PermissionCallback callback;

    public PermissionManager(Activity activity) {
        this.activity = activity;
    }

    // All permissions used
    public String[] getRequiredPermissions() {
        List<String> permissionList = new ArrayList<>();

        permissionList.add(Manifest.permission.RECORD_AUDIO);
        permissionList.add(Manifest.permission.ACCESS_FINE_LOCATION);
        permissionList.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        // These two need no runtime grant, but must still be declared in the manifest
        permissionList.add(Manifest.permission.MODIFY_AUDIO_SETTINGS);
        permissionList.add(Manifest.permission.WAKE_LOCK);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissionList.add(Manifest.permission.BLUETOOTH_CONNECT);
            permissionList.add(Manifest.permission.BLUETOOTH_SCAN);
        }
		
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionList.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        }

        return permissionList.toArray(new String[0]);
    }

    // Find permissions still missing
    private String[] getDeniedPermissions() {
        List<String> deniedList = new ArrayList<>();

        for (String permission : getRequiredPermissions()) {
			Log.d(TAG, "Required permission: " + permission);
            if (!isRuntimePermission(permission)) {
                continue;
            }
            if (ContextCompat.checkSelfPermission(activity, permission) != PackageManager.PERMISSION_GRANTED) {
				Log.d(TAG, "Permission to request: " + permission);
                deniedList.add(permission);
            }
        }
        return deniedList.toArray(new String[0]);
    }

    // Whether the permission needs a runtime grant
    private boolean isRuntimePermission(String permission) {
        return !(permission.equals(Manifest.permission.MODIFY_AUDIO_SETTINGS)
                || permission.equals(Manifest.permission.WAKE_LOCK));
    }

    // Entry point: check and request permissions
    public void checkAndRequestPermissions(PermissionCallback callback) {
        this.callback = callback;

        String[] deniedPermissions = getDeniedPermissions();

        if (deniedPermissions.length == 0) {
            callback.onPermissionGranted();
        } else {
            ActivityCompat.requestPermissions(activity, deniedPermissions, PERMISSION_REQUEST_CODE);
        }
    }

    // Call this from the Activity's onRequestPermissionsResult
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == PERMISSION_REQUEST_CODE) {
            String[] deniedPermissions = getDeniedPermissions();
            if (deniedPermissions.length == 0) {
                callback.onPermissionGranted();
            } else {
                showPermissionDeniedDialog();
            }
        }
    }

    private void showPermissionDeniedDialog() {
        new AlertDialog.Builder(activity)
                .setTitle("Permission is required")
                .setMessage("Please grant all required permissions to use this application properly.")
                .setCancelable(false)
                .setPositiveButton("Close", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        activity.finish();
                    }
                })
                .show();
    }

    // Callback interface
    public interface PermissionCallback {
        void onPermissionGranted();
    }
}
