package radio.yl3ask.ft8yl;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;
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


import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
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

import android.util.Log;

import radio.yl3ask.ft8yl.bluetooth.BluetoothStateBroadcastReceive;
import radio.yl3ask.ft8yl.connector.CableSerialPort;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;

import radio.yl3ask.ft8yl.databinding.MainActivityBinding;
import radio.yl3ask.ft8yl.floatview.FloatView;
import radio.yl3ask.ft8yl.floatview.FloatViewButton;
import radio.yl3ask.ft8yl.grid_tracker.GridTrackerMainActivity;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.ui.ShareLogsProgressDialog;

import radio.yl3ask.ft8yl.ui.ToastMessage;
import radio.yl3ask.ft8yl.ui.ErrorActivity;



import java.util.ArrayList;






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


import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams;

import android.content.res.ColorStateList;


import androidx.core.view.WindowInsetsControllerCompat;


import java.lang.reflect.Field;

import android.os.Looper;
import android.os.Handler;

import android.view.ViewTreeObserver;



import android.content.SharedPreferences;
import androidx.fragment.app.Fragment;

import radio.yl3ask.ft8yl.ui.ConfigFragment;

public class MainActivity extends AppCompatActivity implements RadioSession.Host {
	
	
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
	
	
	// ignore the first callback

	// entry point when the user launches the app
    @Override
    protected void onCreate(Bundle savedInstanceState) {
		LogExt.i(TAG, "onCreate start");
		
		
		 // only code that doesn't touch Views or Fragments may go before super
		initThemeAndAppearance();
		
		//initUiBootPhase();     // new "first block": never touch ViewModel / Recorder / Timer before this; up to here the app only sets its look
		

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

        // Before the listener below: it reports the current screen as soon as it is added.
        // Landscape rests the tab bar as a drop over the screens; portrait keeps it open below them.
        binding.navView.setMenu(R.menu.bottom_nav_menu);
        binding.navView.setCollapsible(getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE);
        binding.navView.setOnPick(id -> {
            openTab(id);
            return kotlin.Unit.INSTANCE;
        });
        navController.addOnDestinationChangedListener((controller, destination, args) -> {
            updatePhoneStopAction();
            binding.navView.setSelected(destination.getId());
            if (vfo != null) vfo.setWaterfallVisible(onSpectrum());
        });
        binding.phoneStopListening.setOnClickListener(v -> {
            if (mainViewModel != null) mainViewModel.stopListening();
        });

    }

    /** True while the rest of a gesture that only closed the tab bar is being swallowed. */
    private boolean closingTabBar;

    /**
     * A touch outside the expanded tab bar only shrinks it back, like closing a popup: it must not
     * also press what lies underneath, such as ENABLE TX or a call row.
     */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (binding != null && (binding.vfoShelf.dismissIfOutside(event) || binding.navView.dismissIfOutside(event)))
            closingTabBar = true;
        if (closingTabBar) {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL)
                closingTabBar = false;
            return true;
        }
        return super.dispatchTouchEvent(event);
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
        if (current.getId() == R.id.flexRadioInfoFragment)
            navController.popBackStack();
        navController.navigate(id);
    }

    private void initNavigationObservers() {
        if (navController == null) return;
        // The restored destination can arrive before initFloatingUi creates the toolbar.
        navController.addOnDestinationChangedListener((controller, destination, arguments) -> {
            int id = destination.getId();
            shouldHideFloatView = id == R.id.menu_nav_config || id == R.id.menu_nav_history
                    || id == R.id.countFragment;
            if (floatView != null) floatView.setVisibility(shouldHideFloatView ? View.GONE : View.VISIBLE);
        });
    }

	private void startMainProgram() {
		
		LogExt.d("BOOT", ">>> startMainProgram() ENTER <<<");
		
		// Process-wide setup (logging, crash handling) belongs to AppContext, servers to the session.
		
		LogExt.d("BOOT", "3) initSystemServices");
		initSystemServices(); 		// Android system service components
		
		LogExt.d("BOOT", "4) initViewModelAndCore");
		initViewModelAndCore();   	// core logic layer; mainViewModel is created here
		
		LogExt.d("BOOT", "5) initUiObservers");
		initUiObservers(); //bind data state to the UI
		
		LogExt.d("BOOT", "6) initDataLoading");
		mainViewModel.startAfterPermission();
		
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
			// Sides too: in landscape a navigation bar or cutout can sit on the left or right edge.
			Insets nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()
					| WindowInsetsCompat.Type.displayCutout());
			v.setPadding(nav.left, 0, nav.right, nav.bottom);
			// The shelf rises above the keyboard too, for the free text typed in it.
			int ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
			binding.vfoShelf.getPanel().setPadding(0, 0, 0, Math.max(nav.bottom, ime));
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
				if ( preferences().controlMode == ControlMode.CAT &&
						preferences().connectMode == ConnectMode.USB_CABLE) {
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
        if (logModel().getImport().getProgress().getValue().running) {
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

        radio.yl3ask.ft8yl.ui.StateFlows.observe(this, settings().getBluetoothCat(), enabled -> {
            if (enabled) {
                registerBluetoothReceiver();
            } else {
                unregisterBluetoothReceiver();
            }
        });

	}
	
	
	// initViewModelAndCore Remark: core logic layer; mainViewModel is created here
	// Create and initialize the app's core logic layer:
	// MainViewModel, Timer, Recorder, FT8/FT4 core objects.
	// App data and state exist only after this phase.
	// Does not touch Views or set UI behavior.
	
	/** The session model this activity and its fragments share; only the activity creates it. */
	@Override public MainViewModel radioModel() {
		if (mainViewModel == null) mainViewModel = RadioSession.model(this);
		return mainViewModel;
	}

	private radio.yl3ask.ft8yl.ui.VfoEditor vfo;

	/** The VFO controls in the tab bar's shelf; its own timeout closing it closes the shelf. */
	public radio.yl3ask.ft8yl.ui.VfoEditor vfo() {
		if (vfo == null) {
			vfo = new radio.yl3ask.ft8yl.ui.VfoEditor(radioModel(), binding.vfoShelf.getPanel(), this,
				shown -> { if (!shown && shelfContent == SHELF_RX) closeShelf(); });
			vfo.setWaterfallVisible(onSpectrum());
		}
		return vfo;
	}

	private boolean onSpectrum() {
		NavDestination destination = navController == null ? null : navController.getCurrentDestination();
		return destination != null && destination.getId() == R.id.menu_nav_spectrum;
	}

	/** What the shelf under the tab bar shows: nothing, the VFO controls or the transmit controls. */
	private static final int SHELF_NONE = 0, SHELF_RX = 1, SHELF_TX = 2;
	private int shelfContent = SHELF_NONE;
	private radio.yl3ask.ft8yl.ui.TxEditor tx;

	private radio.yl3ask.ft8yl.ui.TxEditor tx() {
		if (tx == null) tx = new radio.yl3ask.ft8yl.ui.TxEditor(radioModel(), binding.vfoShelf.getPanel(), this,
				new radio.yl3ask.ft8yl.ui.TxEditor.Pin() {
					@Override public boolean getPinned() { return AppContext.layout().getShelfPinned(); }
					@Override public void setPinned(boolean on) { pinTxShelf(on); }
				});
		return tx;
	}

	/**
	 * Pinned transmit controls stay open over other touches, tabs, rotation and leaving the app, until
	 * the operator unpins or closes them.
	 */
	private void pinTxShelf(boolean on) {
		AppContext.layout().setShelfPinned(on);
		binding.vfoShelf.setPinned(on && shelfContent == SHELF_TX);
		makeRoomForShelf.run();
	}

	private void restorePinnedShelf() {
		if (mainProgramStarted && mainViewModel != null && AppContext.layout().getShelfPinned()
				&& binding.navView.getVisibility() == View.VISIBLE && !binding.vfoShelf.isOpen()) openShelf(SHELF_TX);
	}

	/** In portrait the pinned shelf takes its height from the screens, so the newest rows stay in view. */
	private final Runnable makeRoomForShelf = () -> {
		boolean room = binding.vfoShelf.getPinned() && binding.vfoShelf.isOpen()
				&& getResources().getConfiguration().orientation
						!= android.content.res.Configuration.ORIENTATION_LANDSCAPE;
		int bottom = room ? binding.vfoShelf.getPanel().getHeight() : 0;
		android.view.ViewGroup.MarginLayoutParams params =
				(android.view.ViewGroup.MarginLayoutParams) binding.fragmentContainerView.getLayoutParams();
		if (params.bottomMargin == bottom) return;
		params.bottomMargin = bottom;
		binding.fragmentContainerView.setLayoutParams(params);
	};

	/** Opens the shelf under the tab bar with the VFO controls in it. */
	public void openVfo() {
		openShelf(SHELF_RX);
	}

	/**
	 * Shows [which] in the shelf, swapping out the other content without closing the shelf. Both
	 * follow the session's transmitter, which exists once the core is ready.
	 */
	private void openShelf(int which) {
		if (!Boolean.TRUE.equals(radioModel().coreInitialized.getValue())) return;
		int previous = shelfContent;
		shelfContent = which;
		if (previous != which) hideShelfContent(previous);
		if (which == SHELF_RX) vfo().show();
		else tx().show();
		binding.vfoShelf.setPinned(which == SHELF_TX && AppContext.layout().getShelfPinned());
		binding.vfoShelf.open();
		makeRoomForShelf.run();
	}

	/** A wing tap: closes the shelf when it already shows that wing's controls, else shows them. */
	private void toggleShelf(int which) {
		if (binding.vfoShelf.isOpen() && shelfContent == which) closeShelf();
		else openShelf(which);
	}

	/** Closing the transmit controls also unpins them; closing the VFO controls uncovers pinned ones. */
	private void closeShelf() {
		if (shelfContent == SHELF_RX && AppContext.layout().getShelfPinned()) {
			openShelf(SHELF_TX);
			return;
		}
		if (shelfContent == SHELF_TX) pinTxShelf(false);
		binding.vfoShelf.close();
	}

	private void hideShelfContent(int which) {
		if (which == SHELF_RX && vfo != null) vfo.hide();
		if (which == SHELF_TX && tx != null) tx.hide();
	}

	/** The tab bar's wings: the confirmed RX dial and mode, and the TX state; each opens its shelf. */
	private void bindTabBarWings() {
		radio.yl3ask.ft8yl.ui.StateFlows.observe(this, mainViewModel.bands.getStates(),
				state -> binding.navView.setRxHz(state.confirmedHz));
		androidx.lifecycle.Observer<Boolean> mode = changed -> binding.navView.setRxMode(
				Boolean.TRUE.equals(mainViewModel.phoneMode.getValue()) ? preferences().phoneModulation
						: Boolean.TRUE.equals(mainViewModel.ft4Mode.getValue()) ? "FT4" : "FT8");
		mainViewModel.ft4Mode.observe(this, mode);
		mainViewModel.phoneMode.observe(this, mode);
		// The phone modulation (USB, LSB...) can change in settings without a mode switch.
		radio.yl3ask.ft8yl.ui.StateFlows.observe(this, settings().getSettings(), saved -> mode.onChanged(null));
		radio.yl3ask.ft8yl.ui.StateFlows.observe(this, mainViewModel.txStatus, binding.navView::setTxStatus);
		binding.vfoShelf.setBar(binding.navView);
		// Wait for a section to finish unfolding rather than resize the screens on every frame.
		binding.vfoShelf.getPanel().addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
			if (b - t == ob - ot) return;
			v.removeCallbacks(makeRoomForShelf);
			v.postDelayed(makeRoomForShelf, 100);
		});
		binding.navView.setOnRxTap(() -> {
			toggleShelf(SHELF_RX);
			return kotlin.Unit.INSTANCE;
		});
		// With a digit selected, Spectrum's waterfall drags tune it: they must not close the shelf.
		binding.vfoShelf.setKeepsOutsideTouches(() -> shelfContent == SHELF_RX && vfo != null && vfo.ownsWaterfall()
				&& onSpectrum());
		binding.vfoShelf.setOnDismiss(() -> {
			closeShelf();
			return kotlin.Unit.INSTANCE;
		});
		binding.vfoShelf.setOnClosed(() -> {
			int closed = shelfContent;
			shelfContent = SHELF_NONE;
			hideShelfContent(closed);
			makeRoomForShelf.run();
			return kotlin.Unit.INSTANCE;
		});
		binding.navView.setOnTxTap(() -> {
			toggleShelf(SHELF_TX);
			return kotlin.Unit.INSTANCE;
		});
	}

	private void initViewModelAndCore(){
		
		radioModel();
        mainViewModel.listening.observe(this, active -> updatePhoneStopAction());
        bindTabBarWings();
		
		
		mainViewModel.coreInitialized.observe(this, ready -> {
            if (Boolean.TRUE.equals(ready) && mainViewModel.consumeStationSetupRequest()) {
                openTab(R.id.menu_nav_config);
            }
            if (Boolean.TRUE.equals(ready)) restorePinnedShelf();
        });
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
		mainViewModel.ft4Mode.observe(this, isFT4 -> {
		   int max = isFT4 ? 7500 : 15000;  // FT4 = 7.5s, FT8 = 15s
		   binding.utcProgressBar.setMax(max);
		   LogExt.d(TAG, "🚀🚀🚀🚀🚀---------------set binding.utcProgressBar.setMax(max)-------------"+max +" "+isFT4);
		   
		   
        });
		
		
		//observe the clock, show the progress bar
        mainViewModel.timerSec.observe(this, new Observer<Long>() {
            @Override
            public void onChanged(Long aLong) {
                RadioState state = RadioState.current();
                long now = UtcTimer.getSystemTime();
                if (state.phoneMode) {
                    binding.utcProgressBar.setProgress(0);
                    return;
                }
                if (mainViewModel.ft8TransmitSignal != null &&
						mainViewModel.ft8TransmitSignal.sequential == UtcTimer.sequential(now, state.isFT4)
                        && mainViewModel.ft8TransmitSignal.isActivated()) {
                    binding.utcProgressBar.setBackgroundColor(getColor(R.color.calling_list_isMyCall_color));
                } else {
                    binding.utcProgressBar.setBackgroundColor(getColor(R.color.progresss_bar_back_color));
					binding.utcProgressBar.setProgressTintList( ColorStateList.valueOf(0xFFFFFF00) ); // BV6LC 
                }
				
				int slotTimeMs = state.isFT4 ? 7500 : 15000;
				int progressMs = (int)(now % slotTimeMs);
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
                            binding.vfoShelf.close();
                            binding.navView.collapse();
                            binding.navView.setVisibility(View.GONE);
                            if (button != null) {
                                button.setImageResource(R.drawable.lucide_minimize);
                            }
                        } else {
                            binding.navView.setVisibility(View.VISIBLE);
                            restorePinnedShelf();
                            if (button != null) {
                                button.setImageResource(R.drawable.lucide_maximize);
                            }
                        }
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
        Uri uri = intent.getData();
        if (uri == null) return;
        // The import belongs to the log screen's model: it outlives this activity's views.
        if (!logModel().importLog(uri)) ToastMessage.show("A log import is already running");
        showShareDialog();
    }

    private radio.yl3ask.ft8yl.ui.LogViewModel logModel() {
        return new androidx.lifecycle.ViewModelProvider(this).get(radio.yl3ask.ft8yl.ui.LogViewModel.class);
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
	
	private void initTimeSync(){	// GPS / NTP
	}
	
	
    /** Show the import's progress. */
    private void showShareDialog() {
        if (dialog != null) dialog.dismiss();
        dialog = new ShareLogsProgressDialog(this, logModel().getImport(), true);
        dialog.show();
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
		if (ports.size() >= 1 && preferences().connectMode == ConnectMode.USB_CABLE) {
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
		if (binding != null && binding.vfoShelf.isOpen()) {
			closeShelf();
			return;
		}
		
		if (isExitDialogShown) {
			// dialog already shown: ignore extra triggers
			return;
		}
		
		
		// at the top level, always ask before exiting
		if (isAtRootDestination()) {
			isExitDialogShown = true;
			
			new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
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
        stopService(new android.content.Intent(this, FT8ForegroundService.class));
        finishAndRemoveTask();
    }


    /**
     * Register the Bluetooth action broadcast
     */
    private void registerBluetoothReceiver() {
        if (mReceive != null) return;
        mReceive = new BluetoothStateBroadcastReceive(mainViewModel);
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


    private void updatePhoneStopAction() {
        if (binding == null) return;
        binding.phoneStopListening.setVisibility(!onSpectrum() && mainViewModel != null
                && Boolean.TRUE.equals(mainViewModel.listening.getValue()) ? View.VISIBLE : View.GONE);
    }

    @Override protected void onStop() {
        // Hidden directly: a stopped window may never finish the closing slide. This ends the rig
        // polling and any dialog the panel opened.
        int shown = shelfContent;
        shelfContent = SHELF_NONE;
        hideShelfContent(shown);
        if (binding != null) binding.vfoShelf.close();
        if (mainViewModel != null && !isChangingConfigurations()) mainViewModel.stopListening();
        super.onStop();
    }

	@Override
	protected void onStart() {
		super.onStart();
		restorePinnedShelf();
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
		// In landscape the drop is small and movable: notices sit on the bottom edge as if there were no bar.
		if (binding != null) ToastMessage.attach(binding.getRoot(),
				getResources().getConfiguration().orientation
						== android.content.res.Configuration.ORIENTATION_LANDSCAPE ? null : binding.navView);
		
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

			
			// A dialog must not outlive its window; the import goes on and the next activity shows it.
			if (dialog != null) {
				dialog.dismiss();
				dialog = null;
			}
			
			// BV6LC
			//}
		}
		
        super.onDestroy();
		
		
		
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

	private boolean isAtRootDestination() {
		if (navController == null) return true;

		int currentId = navController.getCurrentDestination().getId();
		int startId = navController.getGraph().getStartDestinationId();

		return currentId == startId;
	}

}