package radio.yl3ask.ft8yl;
/**
 * Main Activity. The app is built on Fragments, each implementing one feature.
 * ----2022.5.6-----
 * Responsibilities:
 * 1. Create the MainViewModel, which lives for the whole lifecycle (recording, decoding, etc.).
 * 2. Request recording and storage permissions.
 * 3. Fragment navigation.
 * 4. Prompt after a USB serial device connects
 * @author BG7YOZ
 * @date 2022.5.6
 * -----2025.6.2
 * 1. Refresh the list when a USB device is plugged in
 */


import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.AlertDialog;


import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;

import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

import androidx.lifecycle.Observer;
import androidx.navigation.NavController;
import androidx.navigation.NavDestination;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.NavigationUI;

import android.util.Log;

import radio.yl3ask.ft8yl.bluetooth.BluetoothStateBroadcastReceive;
import radio.yl3ask.ft8yl.callsign.CallsignDatabase;
import radio.yl3ask.ft8yl.connector.CableSerialPort;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;

import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.database.OnAfterQueryConfig;
import radio.yl3ask.ft8yl.database.OperationBand;
import radio.yl3ask.ft8yl.databinding.MainActivityBinding;
import radio.yl3ask.ft8yl.floatview.FloatView;
import radio.yl3ask.ft8yl.floatview.FloatViewButton;
import radio.yl3ask.ft8yl.grid_tracker.GridTrackerMainActivity;
import radio.yl3ask.ft8yl.log.ImportSharedLogs;
import radio.yl3ask.ft8yl.log.OnShareLogEvents;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.ui.FreqDialog;
import radio.yl3ask.ft8yl.ui.OperatingSettings;
import radio.yl3ask.ft8yl.ui.SetVolumeDialog;
import radio.yl3ask.ft8yl.ui.ShareLogsProgressDialog;

import radio.yl3ask.ft8yl.ui.ToastMessage;
import radio.yl3ask.ft8yl.ui.ErrorActivity;

import java.io.IOException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.BufferedReader;
import java.io.FileReader;


import java.util.ArrayList;


import androidx.lifecycle.ViewModelProvider;

import java.io.StringWriter;
import java.io.PrintWriter;


import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;

import androidx.core.view.WindowCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;

import android.view.Window;

import android.util.TypedValue;       // dp->px conversion
import android.view.ViewGroup;        // MarginLayoutParams

import android.widget.FrameLayout;
import android.view.Gravity;

import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams;

import android.content.res.ColorStateList;

import android.content.res.Configuration;

import androidx.core.view.WindowInsetsControllerCompat;


import java.lang.reflect.Field;

import android.os.Looper;
import android.os.Handler;

import android.view.ViewTreeObserver;

import android.content.pm.ActivityInfo;


import android.content.SharedPreferences;
import androidx.fragment.app.Fragment;

import radio.yl3ask.ft8yl.ui.ConfigFragment;

public class MainActivity extends AppCompatActivity {
	private Thread.UncaughtExceptionHandler defaultHandler;
	
	
    private BluetoothStateBroadcastReceive mReceive;
	private static final String ACTION_USB_PERMISSION = "radio.yl3ask.ft8yl.USB_PERMISSION";
	private UsbManager usbManager;
	
	
    private static final String TAG = "MainActivity";
    private MainViewModel mainViewModel;
    private NavController navController;
    private static boolean animatorRunned = false;

    private MainActivityBinding binding;
    private FloatView floatView;
	
	private ShareLogsProgressDialog dialog = null;//dialog shown while generating a shared log
	// A recreated activity (rotation) still holds the launch intent; it must not import it again.
	private boolean recreated;
	
	
	private boolean isExitDialogShown = false; //reentrancy guard
	private boolean shouldHideFloatView = false; // whether to hide the float window

	// permissions
	private PermissionManager permissionManager;

	private boolean audioPermissionGranted = false;
	private boolean mainProgramStarted = false;
	private boolean ft8ObserversBound = false;
	
	
	// ignore the first callback

	// entry point when the user launches the app
    @Override
    protected void onCreate(Bundle savedInstanceState) {
		LogExt.i(TAG, "onCreate start");
		
		
		 // only code that doesn't touch Views or Fragments may go before super
		initThemeAndAppearance();
		
		//initUiBootPhase();     // new "first block": never touch ViewModel / Recorder / Timer before this; up to here the app only sets its look
		
		// save the system's original handler first
        defaultHandler = Thread.getDefaultUncaughtExceptionHandler();

		super.onCreate(savedInstanceState);
		recreated = savedInstanceState != null;
		
		   // View / Fragment / NavController may be touched from here on
		initViewBinding();
		initWindowInsets();
		initNavigation();
		initNavigationObservers();

		/* Restore the previous rotation */
		// force landscape

		// decide at runtime which permissions are needed
		permissionManager = new PermissionManager(this);

        permissionManager.checkAndRequestPermissions(new PermissionManager.PermissionCallback() {
            @Override
				public void onPermissionGranted() {
					LogExt.d("BOOT", "onPermissionGranted()");
					audioPermissionGranted = true;
					
					
					if (mainProgramStarted) {
						LogExt.i("BOOT", "startMainProgram already started, skip");
						return;
					}
					mainProgramStarted = true;
					LogExt.d("BOOT", "onPermissionGranted()");
					
					// tell the ViewModel the recording permission is ready
					//}

					audioPermissionGranted = true;
					
					
					startMainProgram();   // go straight in
				}
			}
		);

	}

	/**
	 
		Phase 1.1 – Theme & Appearance Setup
		Choose the app appearance (dark / light / follow system)
		Must run before setContentView()
	 *
	 * Only decides the appearance.
	 * Must be called before setContentView().
	 * Must not touch View / ViewModel / Recorder / Timer.
	 */
	private void initThemeAndAppearance() {
		// load the darkMode setting (e.g. from SharedPreferences or SQLite)
		SharedPreferences prefs = getSharedPreferences("ft8tw_config", MODE_PRIVATE);
		// 0 = follow system, 1 = force light, 2 = force dark
		
		int darkMode = prefs.getInt("darkMode", 0);
		// sync to global state (appearance only)
		GeneralVariables.darkModeSetting = darkMode;
		
		// this LiveData only holds appearance state; no UI observer exists yet
		
		// 
		switch (GeneralVariables.darkModeSetting) {
			case 1: // force light
				AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
				break;
			case 2: // force dark
				AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
				break;
			default: // follow system
				AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
				break;
		}
	}
	
	// ─────────────────────────────────────
	// Phase 1.2 – View Inflation & Binding (Layout / ViewBinding)
	// inflate the layout, create the ViewBinding
	// set saveEnabled to keep Fragment state from bloating
	// ─────────────────────────────────────
	private void initViewBinding() {
		binding = MainActivityBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		
		//2026/1/5 disable automatic Fragment / Nav state saving to avoid excess memory use
		binding.fragmentContainerView.setSaveEnabled(false);
		binding.navView.setSaveEnabled(false);
		binding.getRoot().setSaveEnabled(false);
		//------------------------------------------
		

	}
	
	// ─────────────────────────────────────
	// Phase 1.3 – Window Insets & Safe Area (Insets / Cutout / Edge-to-Edge)
	// handle status bar / navigation bar / cutout
	// edge-to-edge UI groundwork
	// ─────────────────────────────────────
	private void initWindowInsets() {
		Window window = getWindow();
		WindowCompat.setDecorFitsSystemWindows(window, false);
		
		// 2. set layoutInDisplayCutoutMode (ALWAYS would extend content into the notch)
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			WindowManager.LayoutParams lp = window.getAttributes();
			lp.layoutInDisplayCutoutMode =
				WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
			window.setAttributes(lp);
		}
		
		
		// 1. container keeps only the top inset
		ViewCompat.setOnApplyWindowInsetsListener(binding.container, (v, insets) -> {
			// SDK35+ must include displayCutout, otherwise the top inset misses the notch height
			int mask = WindowInsetsCompat.Type.statusBars();
			if (Build.VERSION.SDK_INT >= 35) {
				mask |= WindowInsetsCompat.Type.displayCutout();
			}
			Insets topInset = insets.getInsets(mask);
			v.setPadding(topInset.left, topInset.top, topInset.right, 0);
			return insets;
		});	
		
		
		// keep the status bar visible
		WindowInsetsControllerCompat ic = WindowCompat.getInsetsController(window, binding.getRoot());
		ic.show(WindowInsetsCompat.Type.statusBars());
		ic.setSystemBarsBehavior(
			WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
		);
		
		
		//prevent sleep / keep screen on
        radio.yl3ask.ft8yl.ui.ScreenAwake.apply(this);
		
		
	}
	
	/**
	 * Phase 1.4 – Navigation Skeleton Setup
	 *
	 * Only links the NavController with the BottomNavigationView;
	 * no screen behavior logic
	 */
	
	private void initNavigation() {
		//Fragment navigation
        NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.fragmentContainerView);
        
		
		//assert navHostFragment != null;//assert not null
		if (navHostFragment == null) {
			throw new IllegalStateException(
				"NavHostFragment not found. " +
				"Did you forget to set fragmentContainerView in main_activity?"
			);
		}

        navController = navHostFragment.getNavController();

        navController.addOnDestinationChangedListener((controller, destination, args) -> updatePhoneStopAction());
        binding.phoneStopListening.setOnClickListener(v -> {
            if (mainViewModel != null) mainViewModel.stopListening();
        });

        NavigationUI.setupWithNavController(binding.navView, navController);
        binding.navView.setOnItemSelectedListener(item -> {
            openTab(item.getItemId());
            return true;
        });
    }

    /** Keep Decode as the back destination for every top-level page. */
    public void openTab(int tabId) {
        NavDestination current = navController.getCurrentDestination();
        if (current == null || current.getId() == tabId) return;

        int startId = navController.getGraph().getStartDestinationId();
        navController.popBackStack(startId, false);
        if (navController.getPreviousBackStackEntry() != null) {
            // Older versions could push Decode itself many times. Drop those restored copies too.
            NavOptions reset = new NavOptions.Builder()
                    .setPopUpTo(navController.getGraph().getId(), false).build();
            navController.navigate(startId, null, reset);
        }
        if (tabId != startId) navController.navigate(tabId);
    }

    private void openRadioInfo(int id) {
        NavDestination current = navController.getCurrentDestination();
        if (current == null || current.getId() == id) return;
        if (current.getId() == R.id.flexRadioInfoFragment || current.getId() == R.id.xieguInfoFragment)
            navController.popBackStack();
        navController.navigate(id);
    }

    private void initNavigationObservers() {
        if (navController == null) return;
        // The restored destination can arrive before initFloatingUi creates the toolbar.
        navController.addOnDestinationChangedListener((controller, destination, arguments) -> {
            int id = destination.getId();
            shouldHideFloatView = id == R.id.menu_nav_config || id == R.id.menu_nav_history;
            if (floatView != null) floatView.setVisibility(shouldHideFloatView ? View.GONE : View.VISIBLE);
        });
    }

	private void startMainProgram() {
		
		LogExt.d("BOOT", ">>> startMainProgram() ENTER <<<");
		
		LogExt.d("BOOT", "2) initRuntimeEnvironment");
		initRuntimeEnvironment(); 	// process-wide runtime environment
		
		LogExt.d("BOOT", "3) initSystemServices");
		initSystemServices(); 		// Android system service components
		
		LogExt.d("BOOT", "4) initViewModelAndCore");
		initViewModelAndCore();   	// core logic layer; mainViewModel is created here
		
		LogExt.d("BOOT", "5) initUiObservers");
		initUiObservers(); //bind data state to the UI
		
		LogExt.d("BOOT", "6) initDataLoading");
		initDataLoading();     // formerly InitData()
		
		LogExt.d("BOOT", "7) initUiBehaviors");
		initUiBehaviors();     // FloatView / Animation / Insets (leftovers)
		
		LogExt.d("BOOT", "8) initTimeSync");
		initTimeSync();        // GPS / NTP


		LogExt.d("BOOT", "9) initUiInsetsForContent");
		initUiInsetsForContent();
		
		
		LogExt.d("BOOT", ">>> startMainProgram() DONE <<<");
        androidx.core.content.ContextCompat.startForegroundService(this,
                new android.content.Intent(this, FT8ForegroundService.class));
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 802);
        }
					
		// 3. BottomNavigationView gets its own listener to apply the bottom inset
		ViewCompat.setOnApplyWindowInsetsListener(binding.navView, (v, insets) -> {
			Insets nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars());
			v.setPadding(0, 0, 0, nav.bottom);
			return insets;
		});

        if (mainViewModel.isBTConnected()) {
            //mainViewModel.setBlueToothOn(); // BV6LC: this reconnects Bluetooth on screen rotation and causes errors
        }

		initWelcomeUi();
        
		initFloatingUi();

        //observe whether this is a Flex radio
        mainViewModel.mutableIsFlexRadio.observe(this, new Observer<Boolean>() {
            @Override
            public void onChanged(Boolean aBoolean) {
                if (aBoolean) {
                    //add the Flex config button
                    floatView.addButton(R.id.flex_radio, "flex_radio", R.drawable.lucide_radio_receiver
                            , new View.OnClickListener() {
                                @Override
                                public void onClick(View view) {
                                    openRadioInfo(R.id.flexRadioInfoFragment);
                                }
                            });
                } else {//remove the Flex config button
                    floatView.deleteButtonByName("flex_radio");
                }
            }
        });

        //observe whether this is a Xiegu radio
        mainViewModel.mutableIsXieguRadio.observe(this, new Observer<Boolean>() {
            @Override
            public void onChanged(Boolean aBoolean) {
                if (aBoolean) {
                    //add the Xiegu config button
                    floatView.addButton(R.id.xiegu_radio, "xiegu_radio", R.drawable.lucide_radio_receiver
                            , new View.OnClickListener() {
                                @Override
                                public void onClick(View view) {
                                    openRadioInfo(R.id.xieguInfoFragment);
                                }
                            });
                } else {//remove the Xiegu config button
                    floatView.deleteButtonByName("xiegu_radio");
                }
            }
        });

        //close button of the serial device list
        binding.closeSelectSerialPortImageView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                binding.selectSerialPortLayout.setVisibility(View.GONE);
            }
        });

        //observe serial device list changes
        mainViewModel.mutableSerialPorts.observe(this, new Observer<ArrayList<CableSerialPort.SerialPort>>() {
            @Override
            public void onChanged(ArrayList<CableSerialPort.SerialPort> serialPorts) {
				// only let the user choose in CAT + USB_CABLE mode
				if ( GeneralVariables.controlMode == ControlMode.CAT && 
						GeneralVariables.connectMode == ConnectMode.USB_CABLE) {
					Log.d(TAG, "setSelectUsbDevice------A !!!! "+GeneralVariables.btListen);	
					// reset the dialog flag when the USB device list changes
					if(!GeneralVariables.btListen)
						{
						setSelectUsbDevice();						
						}
					
						
				} else {
					Log.d(TAG, "ConnectMode != USB_CABLE, not updating the device list");
				}
            }
        });
		
				
        //list USB devices
        mainViewModel.getUsbDevice();

		//if the shared-log import thread is still running, show the dialog
        if (Boolean.TRUE.equals(mainViewModel.mutableImportShareRunning.getValue())) {
            showShareDialog();
        }else {
            //read the shared file
			//}
            if (!recreated) doReceiveShareFile(getIntent());
        }

		if(!GeneralVariables.timeSynced){ // don't resync on every screen rotation
			new Handler(Looper.getMainLooper()).postDelayed(() -> {
				mainViewModel.syncTimeWithGpsOrNetwork(
					this,      // context
					this,      // activity
					() -> LogExt.i("MainActivity", "✅ Time sync done"),
					err -> LogExt.e("MainActivity", "❌ Time sync failed: " + err)
				);
			}, 3000); // delay before running
			GeneralVariables.timeSynced=true;
		}

		GeneralVariables.mutableDarkModeSetting.observe(this, new Observer<Integer>() {
			@Override
			public void onChanged(Integer mode) {
				Log.d(TAG, "🌗 DarkMode changed to: " + mode);
				
				
				Fragment navHost =
					getSupportFragmentManager().findFragmentById(R.id.fragmentContainerView);

				Fragment current = null;
				if (navHost instanceof NavHostFragment) {
					current = ((NavHostFragment) navHost)
						.getChildFragmentManager()
						.getPrimaryNavigationFragment();
				}

				boolean isInConfigFragment = current instanceof ConfigFragment;

				// reposition the float window after relayout
				if (floatView != null) {
					floatView.postDelayed(() -> {
						floatView.initLocation(floatView.getFloatBoard());
						// show the float window only outside ConfigFragment  !floatView.isShown()
						
						
					}, 300); // short delay so the screen is fully rebuilt

				}
			}
		});

    }
	
	
	//// initRuntimeEnvironment Remark:
	// Initialize the process-wide runtime environment.
	// Only global, one-time settings unrelated to UI / ViewModel,
	// i.e. Log / Crash Handler / SSE Server / system flags (KEEP_SCREEN_ON).
	// OK: Log, crash handler, SSE server, system flags (KEEP_SCREEN_ON), global Context / Locale / Region
	// Not OK: touching Views, creating the ViewModel, registering observers.
	//// anything touching Window / Insets / DecorView does not belong here
	
	private static void deleteTree(java.io.File file) {
		java.io.File[] children = file.listFiles();
		if (children != null) for (java.io.File child : children) deleteTree(child);
		//noinspection ResultOfMethodCallIgnored: best effort, the files are only leftovers
		file.delete();
	}

	private void initRuntimeEnvironment(){
		
		// init logging
		GeneralVariables.initLogFile(getApplicationContext()); //open the log file

		// The osmdroid map is gone: drop its copied tile file and its tile cache.
		java.io.File cache = getCacheDir(), files = getFilesDir();
		new Thread(() -> {
			deleteTree(new java.io.File(cache, "nightUSGS4Layer.sqlite"));
			deleteTree(new java.io.File(files, "osmdroid"));
		}, "old-map-cleanup").start();
		
		
		// Start the SSE server
		if (GeneralVariables.sseServer == null) {
			GeneralVariables.sseServer = new SseServer(SseServer.DEFAULT_PORT);
		}
		
		
		// global crash handler
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
			// capture the problem

			try {
				// build the string as cheaply as possible
				StringWriter sw = new StringWriter();
				throwable.printStackTrace(new PrintWriter(sw));
				String stack = sw.toString();

				// append only (no read)
				GeneralVariables.writeErrorLog(
					AppContext.getContext(),
					"\n" + System.currentTimeMillis() + "\n" + stack
				);

				// start ErrorActivity only once
				Intent intent = new Intent(
					AppContext.getContext(),
					ErrorActivity.class
				);
				intent.putExtra(
					"error_log_path",
					new File(
						AppContext.getContext().getFilesDir(),
						"ft8tw_log.txt"
					).getAbsolutePath()
				);
				intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
				AppContext.getContext().startActivity(intent);

			} catch (Throwable ignored) {
				// never throw from here
			}

			// exit immediately (no postDelayed)
			android.os.Process.killProcess(android.os.Process.myPid());
			System.exit(10);
			
			// prepare to shut down the radio
			//	// release PTT
			//}

			try {
				// read the full log file (including history)
				String fullLog = GeneralVariables.readErrorLog(AppContext.getContext());
				
				File f = new File(AppContext.getContext().getFilesDir(), "ft8tw_log.txt");
				String filePath = f.getAbsolutePath();

				// write the log to a file
				FileOutputStream fos = null;
				try {
					fos = new FileOutputStream(filePath);
					fos.write(fullLog.getBytes());
				} catch (IOException e) {
					Log.e(TAG, "Failed to write the error log: " + e.getMessage());
				} finally {
					if (fos != null) {
						try {
							fos.close();
						} catch (IOException e) {
							// ignore close failure
						}
					}
				}

				// pass the file path to ErrorActivity
				Intent intent = new Intent(AppContext.getContext(), ErrorActivity.class);
				intent.putExtra("error_log_path", filePath);  // path only
				intent.putExtra("error_title", AppContext.getContext().getString(R.string.error_title));
				//intent.putExtra("error_message", fullLog /* or throwable.toString() */);
				intent.putExtra("debug", "0");
				intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
				AppContext.getContext().startActivity(intent);
			} catch (Throwable t) {
				// if starting ErrorActivity fails too, just exit
			}

            // exit the app to avoid hanging
			
			// don't kill the process right after starting ErrorActivity
			Handler handler = new Handler(Looper.getMainLooper());
			handler.postDelayed(() -> {
				// make sure ErrorActivity is shown
				android.os.Process.killProcess(android.os.Process.myPid());
				System.exit(1);
			}, 300); // 300 ms is safe in practice

			//finishAffinity();   // finish all Activities
			
        });

		//fullscreen
        //getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN

		// simulate a crash
		
		
		//global Context / locale
		GeneralVariables.getInstance().setMainContext(getApplicationContext());

	}
	
	    
	// initSystemServices() Remark: Android system service components.
	// Initialize Android system service components:
	// USB / Bluetooth / BroadcastReceiver / post-permission resources.
	// Only obtains and registers; starts no workflows and doesn't update the UI.
	// Does not observe LiveData or touch Fragments.
	private void initSystemServices(){
		
		
		usbManager = (UsbManager) getApplicationContext().getSystemService(Context.USB_SERVICE);

		IntentFilter filter = new IntentFilter(ACTION_USB_PERMISSION);
		
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
		} else {
			registerReceiver(usbReceiver, filter);
		}

		GeneralVariables.setConnetMode(GeneralVariables.connectMode);
		if( GeneralVariables.controlMode == ControlMode.CAT && 
			GeneralVariables.connectMode == ConnectMode.BLUE_TOOTH) {
			registerBluetoothReceiver();//register the Bluetooth action broadcast (BV6LC 2025/1/5 change
		}
		
		
		//observe Connect Mode changes
        GeneralVariables.mutableconnectMode.observe(this, new Observer<Integer>() {
            @Override
            public void onChanged(Integer s) {
				
                if (GeneralVariables.controlMode == ControlMode.CAT && s==ConnectMode.BLUE_TOOTH) { // monitor only in Bluetooth mode
                    registerBluetoothReceiver();
                } else {
                    unregisterBluetoothReceiver();
                }
				
				// dynamic USB device detection BV6LC
				//	Log.d(TAG, "Switched to CAT+USB_CABLE, resetting USB selection dialog state");
				//}
				
				
				//}
				
				
            }
        });

	}
	
	
	// initViewModelAndCore Remark: core logic layer; mainViewModel is created here
	// Create and initialize the app's core logic layer:
	// MainViewModel, Timer, Recorder, FT8/FT4 core objects.
	// App data and state exist only after this phase.
	// Does not touch Views or set UI behavior.
	
	private void initViewModelAndCore(){
		
		mainViewModel = new ViewModelProvider(this).get(MainViewModel.class);
        mainViewModel.listening.observe(this, active -> updatePhoneStopAction());
		MainViewModel.setMainInstance(mainViewModel); // shared across Activities with GridTrackerMainActivity
		
		
		observeCoreInitialized();   // correct place (ViewModel exists)
		
		
		if (audioPermissionGranted) {
			LogExt.d("BOOT", "deliver audioPermissionGranted to ViewModel");
			mainViewModel.onAudioPermissionGranted();
		}
		
	}
	
	
	// initUiObservers(); Remark:
	// Bind data state to the UI.
	// Only registers LiveData / Observable -> UI observers and click listeners.
	// Keeps display, text, colors and visibility in sync.
	// Does not init core objects or access system resources.
	private void initUiObservers(){
		
		mainViewModel.mutableIsRecording.observe(this, new Observer<Boolean>() {
            @Override
            public void onChanged(Boolean aBoolean) {
                if (aBoolean) {
                    binding.utcProgressBar.setVisibility(View.VISIBLE);
                } else {
                    binding.utcProgressBar.setVisibility(View.GONE);
                }
            }
        });
		
		
		// observe FT4 setting changes
		GeneralVariables.mutableIsFT4.observe(this, isFT4 -> {
		   int max = isFT4 ? 7500 : 15000;  // FT4 = 7.5s, FT8 = 15s
		   binding.utcProgressBar.setMax(max);
		   LogExt.d(TAG, "🚀🚀🚀🚀🚀---------------set binding.utcProgressBar.setMax(max)-------------"+max +" "+isFT4);
		   
		   
        });
		
		
		//observe the clock, show the progress bar
        mainViewModel.timerSec.observe(this, new Observer<Long>() {
            @Override
            public void onChanged(Long aLong) {
                if (GeneralVariables.phoneMode) {
                    binding.utcProgressBar.setProgress(0);
                    return;
                }
                if (mainViewModel.ft8TransmitSignal != null &&
						mainViewModel.ft8TransmitSignal.sequential == UtcTimer.getNowSequential()
                        && mainViewModel.ft8TransmitSignal.isActivated()) {
                    binding.utcProgressBar.setBackgroundColor(getColor(R.color.calling_list_isMyCall_color));
                } else {
                    binding.utcProgressBar.setBackgroundColor(getColor(R.color.progresss_bar_back_color));
					binding.utcProgressBar.setProgressTintList( ColorStateList.valueOf(0xFFFFFF00) ); // BV6LC 
                }
				
				int slotTimeMs = GeneralVariables.isFT4 ? 7500 : 15000;
				int progressMs = (int)(UtcTimer.getSystemTime() % slotTimeMs);
				binding.utcProgressBar.setProgress(progressMs);
				
            }
        });

	}

	private void initUiInsetsForContent(){
		// 2. fragmentContainerView keeps only the nav bar insets (left, right, bottom)
	    ViewCompat.setOnApplyWindowInsetsListener(binding.fragmentContainerView, (v, insets) -> {
		   Insets nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars());
		   // nav.left/nav.right - nav bar on the right in landscape (left on some devices)
		   // nav.bottom - bottom nav bar in portrait
		   v.setPadding(nav.left, 0, nav.right, 0);
		   return insets;
	    });
	}
	
	
	private void initWelcomeUi(){
		//FT8CN Ver %s\nBG7YOZ\n%s
			binding.welcomTextView.setText(String.format(getString(R.string.version_info)
					, GeneralVariables.VERSION, GeneralVariables.BUILD_DATE));
	}
	
	private void initFloatingUi(){
		
		if (floatView != null) return; // prevent recreation
		
		floatView = new FloatView(this, 32);
		floatView.setVisibility(View.GONE);
		
		// 2. add to the container (ConstraintLayout)
		binding.container.addView(floatView);
		
		floatView.setFloatBoard(FloatView.FLOAT_BOARD.RIGHT);
		
		
		// initialize the position after layout completes
		ViewTreeObserver.OnGlobalLayoutListener layoutListener = new ViewTreeObserver.OnGlobalLayoutListener() {
			@Override
			public void onGlobalLayout() {
				floatView.getViewTreeObserver().removeOnGlobalLayoutListener(this); // this refers to the listener itself
				floatView.initLocation();
			}
		};
		
		//add buttons dynamically; prefer static IDs, defined in values/float_button_ids.xml
        floatView.addButton(R.id.float_nav, "float_nav", R.drawable.lucide_maximize
                , new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        FloatViewButton button = floatView.getButtonByName("float_nav");
                        if (binding.navView.getVisibility() == View.VISIBLE) {
                            binding.navView.setVisibility(View.GONE);
                            if (button != null) {
                                button.setImageResource(R.drawable.lucide_minimize);
                            }
                        } else {
                            binding.navView.setVisibility(View.VISIBLE);
                            if (button != null) {
                                button.setImageResource(R.drawable.lucide_maximize);
                            }
                        }
                    }
                });
				
				
        floatView.addButton(R.id.float_freq, "float_freq", R.drawable.lucide_sliders_horizontal // adjust frequency
                , new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        new FreqDialog(binding.container.getContext(), mainViewModel).show();
                    }
                });

        floatView.addButton(R.id.set_volume, "set_volume", R.drawable.lucide_volume_2
                , new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        new SetVolumeDialog(binding.container.getContext(), mainViewModel).show();
                    }
                });
        //open the grid tracker
        floatView.addButton(R.id.grid_tracker, "grid_tracker", R.drawable.lucide_globe
                , new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        Intent intent = new Intent(getApplicationContext(), GridTrackerMainActivity.class);
                        startActivity(intent);
                    }
                });
        // FT8/FT4 operating settings, last like the map's settings button. Phone mode has none.
        FloatViewButton operating = floatView.addButton(R.id.float_operating, "float_operating",
                R.drawable.lucide_settings, v -> OperatingSettings.open(this, mainViewModel));
        operating.setContentDescription(getString(R.string.settings_operating));
        mainViewModel.phoneMode.observe(this, phone ->
                operating.setVisibility(Boolean.TRUE.equals(phone) ? View.GONE : View.VISIBLE));

		floatView.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
		// init buttons (once)
		floatView.setButtonBackgroundResourceId(R.drawable.float_button_style);
        
		floatView.setVisibility(shouldHideFloatView ? View.GONE : View.VISIBLE);

	}

	/**
     * Receive a shared file
     * @param intent intent
     */
    private void doReceiveShareFile(Intent intent) {
        Uri uri = (Uri) intent.getData();

        if (uri != null ) { 
            ImportSharedLogs importSharedLogs = null;
            //show the log import dialog first
            showShareDialog();
            try {

                importSharedLogs = new ImportSharedLogs(mainViewModel);
                Log.e(TAG,"Import started...");
                mainViewModel.mutableImportShareRunning.setValue(true);
                importSharedLogs.doImport(getBaseContext().getContentResolver().openInputStream(uri)
                        ,new OnShareLogEvents() {
                    @Override
                    public void onPreparing(String info) {
                        mainViewModel.mutableShareInfo.postValue(info);
                    }

                    @Override
                    public void onShareStart(int count, String info) {
                        mainViewModel.mutableSharePosition.postValue(0);
                        mainViewModel.mutableShareInfo.postValue(info);
                        mainViewModel.mutableImportShareRunning.postValue(true);
                        mainViewModel.mutableShareCount.postValue(count);
                    }

                    @Override
                    public boolean onShareProgress(int count, int position, String info) {
                        mainViewModel.mutableSharePosition.postValue(position);
                        mainViewModel.mutableShareInfo.postValue(info);
                        mainViewModel.mutableShareCount.postValue(count);
                        return Boolean.TRUE.equals(mainViewModel.mutableImportShareRunning.getValue());
                    }

                    @Override
                    public void afterGet(int count, String info) {
                        mainViewModel.mutableShareInfo.postValue(info);
                        mainViewModel.mutableImportShareRunning.postValue(false);
                    }

                    @Override
                    public void onShareFailed(String info) {
                        mainViewModel.mutableShareInfo.postValue(info);
                    }
                });
            } catch (IOException | RuntimeException e) {
                mainViewModel.mutableImportShareRunning.postValue(false);
                Log.e(TAG, "Shared file import failed: " + e.getMessage());
                ToastMessage.show(e.getMessage());
            }
        }
    }
	
	private void initUiBehaviors(){  // FloatView / Animation / Insets (leftovers)
		binding.initDataLayout.setVisibility(View.VISIBLE);//show the log page
		
		if (!animatorRunned) {
            animationImage();
            animatorRunned = true;
        } else {
            binding.initDataLayout.setVisibility(View.GONE);

        }
		
	}
	
	private void initDataLoading(){  // formerly InitData()
	
	    if (mainViewModel.configIsLoaded) return;//already loaded, don't load again

        //load band data
        if (mainViewModel.operationBand == null) {
            mainViewModel.operationBand = OperationBand.getInstance(getBaseContext(),GeneralVariables.isFT4);
        }

        mainViewModel.databaseOpr.getQslDxccToMap();

		// test: set to FT4
		

        //load all config parameters
        mainViewModel.databaseOpr.getAllConfigParameter(new OnAfterQueryConfig() {
            @Override
            public void doOnBeforeQueryConfig(String KeyName) {

            }

            @Override
            public void doOnAfterQueryConfig(String KeyName, String Value) {
                
				// 
				mainViewModel.notifyConfigLoaded();
				
				
                //the Maidenhead grid already came from the database, but prefer GPS if available
                String grid = MaidenheadGrid.getMyMaidenheadGrid(getApplicationContext());
				// use the configured precision
				grid=grid.substring(0, Math.min( (GeneralVariables.gpsPrecision*2+4),
																				grid.length() )
														);
				
                if (!grid.equals("")) {//got GPS data
                    GeneralVariables.setMyMaidenheadGrid(grid);
                    //write to the database
                    mainViewModel.databaseOpr.writeConfig("grid", grid, null);
                }


				if (mainViewModel.ft8TransmitSignal == null) {
					LogExt.i("BOOT", "ft8TransmitSignal is null");
					return;
				}
				
				
                //callsign or grid empty: go to settings
                if (GeneralVariables.getMyMaidenheadGrid().equals("")
                        || GeneralVariables.myCallsign.equals("")) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {//navigate to settings
                            openTab(R.id.menu_nav_config);
                        }
                    });
                }
				
				// reload the band list for the current GeneralVariables.isFT4
				OperationBand.clearInstance();  // clear the old singleton
				mainViewModel.operationBand = OperationBand.getInstance(getBaseContext(), GeneralVariables.isFT4);

            }
        });

        //callsign-to-grid mappings from past QSOs
        new DatabaseOpr.GetCallsignMapGrid(mainViewModel.databaseOpr.getDb()).execute();

        mainViewModel.getFollowCallsignsFromDataBase();
        //open the callsign location database (currently in-memory)
        if (GeneralVariables.callsignDatabase == null) {
            GeneralVariables.callsignDatabase = CallsignDatabase.getInstance(getBaseContext(), null, 1);
        }
		
		//if (floatView != null)
	
	
	}
	
	private void initTimeSync(){	// GPS / NTP
	}
	
	
    /**
     * Show the log generation dialog
     */
    private void showShareDialog() {
        dialog = new ShareLogsProgressDialog(
                //binding.getRoot().getContext()
				this
                , mainViewModel,true);

        dialog.show();
        mainViewModel.mutableSharePosition.postValue(0);
        mainViewModel.mutableShareInfo.postValue("");
        mainViewModel.mutableShareCount.postValue(0);
    }

	/*
	// build the permission list at runtime
	private void definePermissions() {
			List<String> permissionList = new ArrayList<>();

			permissionList.add(Manifest.permission.RECORD_AUDIO);			 // record audio
			permissionList.add(Manifest.permission.ACCESS_FINE_LOCATION);	// precise GPS location
			permissionList.add(Manifest.permission.ACCESS_COARSE_LOCATION);	// coarse location
			permissionList.add(Manifest.permission.MODIFY_AUDIO_SETTINGS); 	// modify audio settings (no runtime grant needed)
			permissionList.add(Manifest.permission.WAKE_LOCK); 				// prevent sleep (no runtime grant needed)

			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {  			// Android 12+
				permissionList.add(Manifest.permission.BLUETOOTH_CONNECT);	// Bluetooth connect
				permissionList.add(Manifest.permission.BLUETOOTH_SCAN);		// Bluetooth scan
			}

			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { 	// Android 13+
				permissionList.add(Manifest.permission.NEARBY_WIFI_DEVICES);// nearby Wi-Fi devices
			}

			permissions = permissionList.toArray(new String[0]);
		}
	*/
    /**
     * Check permissions
     */

    /**
     * Handle the permission result.
     * Go to the home page whether or not the user denied; don't ask again
     */
    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
		super.onRequestPermissionsResult(requestCode, permissions, grantResults);
		
		Log.e(TAG, "---------onRequestPermissionsResult ");
		permissionManager.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 802) FT8ForegroundService.refreshNotification();

    }


    /**
     * Show the serial device list
     */
    public void setSelectUsbDevice() {
		Log.d(TAG, "######################  setSelectUsbDevice() called");
		
		if(GeneralVariables.btListen){
			Log.d(TAG, "#####################Already connected, not showing options");
			return;
		}
		else
			Log.d(TAG, "#####################Showing options");
		// already shown: return without showing the picker again
        //    Log.d("FT8TW", "USB picker already shown, not showing again");
        //}

        ArrayList<CableSerialPort.SerialPort> ports = mainViewModel.mutableSerialPorts.getValue();
		if (ports == null || ports.isEmpty()) {
			binding.selectSerialPortLayout.setVisibility(View.GONE);
			return;
		}

        binding.selectSerialPortLinearLayout.removeAllViews();
        for (int i = 0; i < ports.size(); i++) {//build the serial device list
            View layout = LayoutInflater.from(getApplicationContext())
                    .inflate(R.layout.select_serial_port_list_view_item, null);
            layout.setId(i);
            TextView textView = layout.findViewById(R.id.selectSerialPortListViewItemTextView);
            textView.setText(ports.get(i).information());
            binding.selectSerialPortLinearLayout.addView(layout);
            layout.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
					CableSerialPort.SerialPort selectedPort = ports.get(view.getId());
					UsbDevice device = selectedPort.usbDevice;
					UsbManager usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
					
					if (usbManager == null) {
						Log.e("USB", "UsbManager is null!");
						Toast.makeText(MainActivity.this, "USB service unavailable", Toast.LENGTH_SHORT).show();
						return;
					}

					Log.d("DEBUG", "Context is " + getApplicationContext());
                    //connect the radio and set its frequency, etc.
						if (usbManager.hasPermission(device)) {
							mainViewModel.connectCableRig(mainViewModel.getContext(), selectedPort);
							binding.selectSerialPortLayout.setVisibility(View.GONE);
						} 
					// if starting ErrorActivity fails too, just exit
					//}
					
					
					else {
						PendingIntent permissionIntent = PendingIntent.getBroadcast(
								MainActivity.this, 0, new Intent(ACTION_USB_PERMISSION), PendingIntent.FLAG_IMMUTABLE);
						usbManager.requestPermission(device, permissionIntent);
					}
					
					
                }
            });
        }

        //serial device picker dialog
		if (ports.size() >= 1 && GeneralVariables.connectMode == ConnectMode.USB_CABLE) {	
            binding.selectSerialPortLayout.setVisibility(View.VISIBLE);
			//GeneralVariables.hasShownUsbSelectDialog = true;  // set true once shown
        } else {//no recognized driver: don't show the picker
            binding.selectSerialPortLayout.setVisibility(View.GONE);
        }
    }

    private void animationImage() {

        ObjectAnimator navigationAnimator = ObjectAnimator.ofFloat(binding.navView, "translationY", 200);
        navigationAnimator.setDuration(3000);
        navigationAnimator.setFloatValues(200, 200, 200, 0);


        ObjectAnimator hideLogoAnimator = ObjectAnimator.ofFloat(binding.initDataLayout, "alpha", 1f, 1f, 1f, 0);
        hideLogoAnimator.setDuration(3000);

        AnimatorSet animatorSet = new AnimatorSet();
        animatorSet.playTogether(navigationAnimator, hideLogoAnimator);
        animatorSet.addListener(new Animator.AnimatorListener() {
            @Override
            public void onAnimationStart(Animator animator) {

            }

            @Override
            public void onAnimationEnd(Animator animator) {
                binding.initDataLayout.setVisibility(View.GONE);
                binding.utcProgressBar.setVisibility(View.VISIBLE);
                //InitFloatView();//show the float window
            }

            @Override
            public void onAnimationCancel(Animator animator) {

            }

            @Override
            public void onAnimationRepeat(Animator animator) {

            }
        });

        animatorSet.start();
    }


    //only called with android:launchMode="singleTask"
    @Override
    protected void onNewIntent(Intent intent) {
        if ("android.hardware.usb.action.USB_DEVICE_ATTACHED".equals(intent.getAction())) {
            mainViewModel.getUsbDevice();
        }else {
            setIntent(intent);//single-task mode, so update the intent
            doReceiveShareFile(getIntent());
        }
        super.onNewIntent(intent);
    }


    @Override
    public void onBackPressed() {
		
		if (isExitDialogShown) {
			// dialog already shown: ignore extra triggers
			return;
		}
		
		
		// at the top level, always ask before exiting
		if (isAtRootDestination()) {
			isExitDialogShown = true;
			
			new AlertDialog.Builder(this)
				.setMessage(getString(R.string.exit_confirmation))
				.setPositiveButton(getString(R.string.exit), (d, w) -> {

					// guard everything
					if (mainViewModel != null
							&& mainViewModel.ft8TransmitSignal != null
							&& mainViewModel.ft8TransmitSignal.isActivated()) {
						mainViewModel.ft8TransmitSignal.setActivated(false);
					}

					isExitDialogShown = false;
					closeThisApp();
				})
				.setNegativeButton(getString(R.string.cancel), (d, w) -> {
					isExitDialogShown = false;
					d.dismiss();
				})
				.setOnDismissListener(d -> isExitDialogShown = false)
				.show();

			return;
		}
		
		//back to the first tab
		int startId = navController.getGraph().getStartDestinationId();
        openTab(startId);
        return;
		
		//}

    }

    private void closeThisApp() {
        // mainViewModel or its children may not be initialized yet
        if (mainViewModel != null) {
            if (mainViewModel.ft8TransmitSignal != null) {
                mainViewModel.ft8TransmitSignal.setActivated(false);
            }
            if (mainViewModel.baseRig != null) {
                if (mainViewModel.baseRig.getConnector() != null) {
                    mainViewModel.baseRig.getConnector().disconnect();
                }
            }
            if (mainViewModel.ft8SignalListener != null) {
                mainViewModel.ft8SignalListener.stopListen();
            }
            mainViewModel = null;
        }
        System.exit(0);
    }


    /**
     * Register the Bluetooth action broadcast
     */
    private void registerBluetoothReceiver() {
        if (mReceive == null) {
            mReceive = new BluetoothStateBroadcastReceive(getApplicationContext(), mainViewModel);
        }
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        intentFilter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        intentFilter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        intentFilter.addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED);
        intentFilter.addAction(AudioManager.EXTRA_SCO_AUDIO_PREVIOUS_STATE);
        intentFilter.addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        intentFilter.addAction(AudioManager.EXTRA_SCO_AUDIO_STATE);
        intentFilter.addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED);
        //intentFilter.addAction(BluetoothAdapter.EXTRA_CONNECTION_STATE); BV6LC
        //intentFilter.addAction(BluetoothAdapter.EXTRA_STATE); BV6LC
		
        intentFilter.addAction("android.bluetooth.BluetoothAdapter.STATE_OFF");
        intentFilter.addAction("android.bluetooth.BluetoothAdapter.STATE_ON");
		
		
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			registerReceiver(mReceive, intentFilter, Context.RECEIVER_NOT_EXPORTED); //Context.RECEIVER_NOT_EXPORTED
		} else {
			registerReceiver(mReceive, intentFilter);
		}

    }

    /**
     * Unregister the Bluetooth action broadcast
     */
    private void unregisterBluetoothReceiver() {
        if (mReceive != null) {
			
			 try {
				unregisterReceiver(mReceive);
			} catch (IllegalArgumentException ignored) {}
			
			
            mReceive = null;
        }
    }


    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        GeneralVariables.resetLaunchSupervision();
    }

    private void updatePhoneStopAction() {
        if (binding == null) return;
        NavDestination destination = navController == null ? null : navController.getCurrentDestination();
        boolean spectrum = destination != null && destination.getId() == R.id.menu_nav_spectrum;
        binding.phoneStopListening.setVisibility(!spectrum && mainViewModel != null
                && Boolean.TRUE.equals(mainViewModel.listening.getValue()) ? View.VISIBLE : View.GONE);
    }

    @Override protected void onStop() {
        if (mainViewModel != null && !isChangingConfigurations()) mainViewModel.stopListening();
        super.onStop();
    }

	@Override
	protected void onPause() {
		if (binding != null) ToastMessage.detach(binding.getRoot());
		super.onPause();
		// save the current orientation
		int orientation = getResources().getConfiguration().orientation;
		getSharedPreferences("app_prefs", MODE_PRIVATE)
				.edit()
				.putInt("last_orientation", orientation)
				.apply();
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (binding != null) ToastMessage.attach(binding.getRoot(), binding.navView);
		
		if (audioPermissionGranted && !mainProgramStarted) {
			LogExt.d("BOOT", "onResume() → startMainProgram()");
			mainProgramStarted = true;
			startMainProgram();
		}
		
		
		// read the last saved orientation
	}

    @Override
    protected void onDestroy() {
        unregisterBluetoothReceiver();
		
		try {
			unregisterReceiver(usbReceiver);
		} catch (IllegalArgumentException e) {
		}
		
		if (mainViewModel != null) {

			
			//avoid a crash from the dialog after rotation
			if (Boolean.TRUE.equals(mainViewModel.mutableImportShareRunning.getValue())) {
				if (dialog != null) {
					dialog.dismiss();
					dialog = null;
				}
			}
			
			// BV6LC
			//}
		}
		
        super.onDestroy();
		
		OperationBand.clearInstance();  // clear the OperationBand static reference
		
		
		// clear via reflection (known Samsung Multi-Window issue)
		
		try {
		View decor = getWindow().getDecorView();
		// get the MultiSplitHandler inside DecorView
		Field handlerField = Class.forName("com.android.internal.policy.DecorView")
								  .getDeclaredField("mMultiSplitHandler");
		handlerField.setAccessible(true);
		Object handler = handlerField.get(decor);
		if (handler != null) {
		  Field windowField = handler.getClass()
									 .getDeclaredField("mWindow");
		  windowField.setAccessible(true);
		  windowField.set(handler, null);
		}
	  } catch (Exception ignored) { }
		
		
    }


	private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
		@Override
		public void onReceive(Context context, Intent intent) {
			String action = intent.getAction();
			if (ACTION_USB_PERMISSION.equals(action)) {
				synchronized (this) {
					UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
					if (device == null) {
						Log.e(TAG, "Got a USB permission event without a device");
						return;
					}

					if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
						Toast.makeText(MainActivity.this, "USB permission granted", Toast.LENGTH_SHORT).show();
						mainViewModel.getUsbDevice();
					} else {
						Toast.makeText(MainActivity.this, "USB permission denied", Toast.LENGTH_SHORT).show();
					}
				}
			}
		}
	};

	private void bindFt8SignalObservers() {
		if (ft8ObserversBound) return;
		ft8ObserversBound = true;

		// FT8 decoded message list
		mainViewModel.mutableFt8MessageList.observe(this, messages -> {
			// TODO: update RecyclerView / ListView
			// e.g.:
		});

		// decoding in progress
		mainViewModel.mutableIsDecoding.observe(this, isDecoding -> {
			// TODO: update UI decoding state
			// e.g. show / hide decoding icon
		});

		// UTC seconds (ticker / clock)
		mainViewModel.timerSec.observe(this, utc -> {
			// TODO: update UTC time display
		});
	}

	private void observeCoreInitialized() {
		mainViewModel.coreInitialized.observe(this, ready -> {
			if (Boolean.TRUE.equals(ready)) {
				LogExt.d("BOOT", "coreInitialized observed → bind FT8 observers again");
				bindFt8SignalObservers(); // bind once more now that the core exists
				
				// Only now is it safe to start the timers
				mainViewModel.ft8SignalListener.restartTimer();
				mainViewModel.ft8TransmitSignal.restartTimer();
				
			}
		});
	}

	
	private boolean isAtRootDestination() {
		if (navController == null) return true;

		int currentId = navController.getCurrentDestination().getId();
		int startId = navController.getGraph().getStartDestinationId();

		return currentId == startId;
	}

}