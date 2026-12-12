package radio.yl3ask.ft8yl.grid_tracker;
/**
 * Main grid tracker window.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.AnimationUtils;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;

import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.database.OnAfterQueryConfig;
import radio.yl3ask.ft8yl.databinding.ActivityGridTrackerMainBinding;
import radio.yl3ask.ft8yl.floatview.FloatView;
import radio.yl3ask.ft8yl.floatview.FloatViewButton;
import radio.yl3ask.ft8yl.ft8transmit.TransmitCallsign;
import radio.yl3ask.ft8yl.log.OnQueryQSLRecordCallsign;
import radio.yl3ask.ft8yl.log.QSLRecordStr;
import radio.yl3ask.ft8yl.timer.UtcTimer;
import radio.yl3ask.ft8yl.ui.CallingListAdapter;
import radio.yl3ask.ft8yl.ui.FreqDialog;
import radio.yl3ask.ft8yl.ui.SetVolumeDialog;
import radio.yl3ask.ft8yl.ui.ToastMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;


import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.view.WindowInsetsCompat;


public class GridTrackerMainActivity extends AppCompatActivity {
    private static final String TAG = "GridTrackerMainActivity";
    private static final String DataConfigShowMode = "tracker_show_mode";
    private static final String DataConfigShowQsx = "tracker_show_qsx";
    private static final String DataConfigShowCQ = "tracker_show_cq";
    private static final String DataConfigMapSource = "tracker_map_source";
    private static final String DataConfigDayNight = "tracker_map_day_night";
    private static final String DataConfigMuf = "tracker_map_muf";
    private MufOverlay mufOverlay;
    private static final String DataConfigSpots = "tracker_map_spots";
    private SpotFeed spotFeed;
    private boolean spotsOn = true;
    private boolean isResumed;

    private MainViewModel mainViewModel;
    private ActivityGridTrackerMainBinding binding;
    private FloatView floatView;
    private FloatViewButton transButton;
    private TrackerMap trackerMap;

    private RecyclerView callMessagesRecyclerView;
    private CallingListAdapter callingListAdapter;
    private boolean messageListIsClose = false;
    private boolean configBarIsClose = false;
    private QSLRecordStr qlsRecorder = null;//for showing log records
    private MutableLiveData<ArrayList<QSLRecordStr>> qslRecordList = new MutableLiveData<>();
    public static final int DRAW_LINE = 1;


    @SuppressLint("NotifyDataSetChanged")
    protected void doAfterCreate() {
        //Set up the message list
        callingListAdapter.refresh();
        callMessagesRecyclerView.scrollToPosition(callingListAdapter.getItemCount() - 1);

        setTipsRadioGroupClickerListener();//display mode radio group
        setShowTipsSwitchClickerListener();//show info windows switch
        readConfig();

        //Read the intent extras; if present, draw the messages they carry
        //Draw the message selected in the log screen
        Intent intentGet = getIntent();
        qlsRecorder = (QSLRecordStr) intentGet.getSerializableExtra("qslList");
        if (qlsRecorder != null) {
            drawMessage(qlsRecorder);
        }
        //Draw all messages returned by the log screen query
        String queryKey = intentGet.getStringExtra("qslAll");
        int queryFilter = intentGet.getIntExtra("queryFilter", 0);
        if (queryKey != null) {
            ToastMessage.show(GeneralVariables.getStringFromResource(R.string.tracker_query_qso_info));
            mainViewModel.databaseOpr.getQSLRecordByCallsign(true, 0, queryKey, queryFilter
                    , new OnQueryQSLRecordCallsign() {
                        @Override
                        public void afterQuery(ArrayList<QSLRecordStr> records) {
                            qslRecordList.postValue(records);
                        }
                    });
        }
    }


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);


        //Keep the screen on
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                , WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        //Dark mode
        getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_YES);

        
		/*
		//Full screen
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                , WindowManager.LayoutParams.FLAG_FULLSCREEN);
		*/
		
		// Full screen (replaces FLAG_FULLSCREEN) 2025/11/08
		WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

		WindowInsetsControllerCompat controller =
				new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());

		controller.hide(WindowInsetsCompat.Type.systemBars()); // hide status and navigation bars
		controller.setSystemBarsBehavior(
				WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
		);
		


        //mainViewModel = MainViewModel.getInstance(this);
		//mainViewModel=MainViewModel.getInstance();
		// Prefer the instance MainActivity already initialized (with the radio connection) over creating an unconnected one
		mainViewModel = MainViewModel.getMainInstance();
		if (mainViewModel == null) {
			mainViewModel = new ViewModelProvider(this).get(MainViewModel.class);
		}
		
        binding = ActivityGridTrackerMainBinding.inflate(getLayoutInflater());

        trackerMap = new TrackerMap(this, binding.azimuthalMap, binding.azimuthalPopups, mainViewModel);


        callMessagesRecyclerView = binding.callMessagesRecyclerView;
        callingListAdapter = new CallingListAdapter(this, mainViewModel
                , mainViewModel.ft8Messages, CallingListAdapter.ShowMode.TRACKER);
        callMessagesRecyclerView.setLayoutManager(new LinearLayoutManager(this));
        callMessagesRecyclerView.setAdapter(callingListAdapter);


        callingListAdapter.setOnItemClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                int position = (int) view.getTag();
                if (position == -1) {
                    return;
                }
                // The position indexes the adapter's snapshot, not the live list the decoder trims.
                Ft8Message msg = callingListAdapter.getMessageByPosition(position);
                if (msg == null) return;

                if (msg.checkIsCQ()) {
                    trackerMap.focusCq(msg, mainViewModel.databaseOpr);
                } else if (trackerMap.focusPath(msg, mainViewModel.databaseOpr)) {
                    closeMessages();
                }
            }
        });
        //Message list swipe, for quick calling
        initRecyclerViewAction();

        //Observe the decode count
        mainViewModel.mutable_Decoded_Counter.observe(this, new Observer<Integer>() {
            @SuppressLint({"DefaultLocale", "NotifyDataSetChanged"})
            @Override
            public void onChanged(Integer integer) {
            }
        });
        mainViewModel.mutableIsDecoding.observe(this, new Observer<Boolean>() {
            @Override
            public void onChanged(Boolean aBoolean) {
                if (aBoolean) {
                    trackerMap.clearDecodes();
                }
            }
        });
        mainViewModel.mutableFt8MessageList.observe(this, new Observer<ArrayList<Ft8Message>>() {
            @SuppressLint("NotifyDataSetChanged")
            @Override
            public void onChanged(ArrayList<Ft8Message> messages) {
                if (mainViewModel.currentMessages == null) return;
                ArrayList<Ft8Message> tempMsg = new ArrayList<>(mainViewModel.currentMessages);
                callingListAdapter.refresh();
                if (callMessagesRecyclerView.computeVerticalScrollRange()
                        - callMessagesRecyclerView.computeVerticalScrollExtent()
                        - callMessagesRecyclerView.computeVerticalScrollOffset() < 500) {
                    callMessagesRecyclerView.scrollToPosition(callingListAdapter.getItemCount() - 1);
                }

                binding.gridMessageTextView.setText(String.format("%s %s"
                        , String.format(GeneralVariables.getStringFromResource(
                                        R.string.tracker_decoded_new)
                                , mainViewModel.currentDecodeCount), String.format(
                                getString(R.string.decoding_takes_milliseconds)
                                , mainViewModel.getDecodeDurationMs().getValue()  )));


                //Draw lines between stations
                //Plot CQ stations
                for (Ft8Message msg : tempMsg) {
                    trackerMap.addMessage(msg, mainViewModel.databaseOpr);
                }
                trackerMap.showPopups();
                //}
            }
        });


        //Transmit message box animation
        binding.transmittingMessageTextView.setAnimation(AnimationUtils.loadAnimation(this
                , R.anim.view_blink));
        //Observe transmit state; bind late via coreInitialized in case ft8TransmitSignal is not initialized yet
        mainViewModel.coreInitialized.observe(this, ready -> {
            if (Boolean.TRUE.equals(ready) && mainViewModel.ft8TransmitSignal != null) {
                mainViewModel.ft8TransmitSignal.mutableIsTransmitting.observe(this,
                        new Observer<Boolean>() {
                            @Override
                            public void onChanged(Boolean aBoolean) {
                                if (aBoolean) {
                                    binding.transmittingLayout.setVisibility(View.VISIBLE);
                                } else {
                                    binding.transmittingLayout.setVisibility(View.GONE);
                                }
                            }
                        });

                //Observe changes to the transmit message
                mainViewModel.ft8TransmitSignal.mutableTransmittingMessage.observe(this,
                        new Observer<String>() {
                            @Override
                            public void onChanged(String s) {
                                binding.transmittingMessageTextView.setText(s);
                            }
                        });
            }
        });


        //Observe the clock to update the progress bar
        mainViewModel.timerSec.observe(this, new Observer<Long>() {
            @Override
            public void onChanged(Long aLong) {
                // ft8TransmitSignal may not be initialized yet
                if (mainViewModel.ft8TransmitSignal != null
                        && mainViewModel.ft8TransmitSignal.sequential == UtcTimer.getNowSequential()
                        && mainViewModel.ft8TransmitSignal.isActivated()) {
                    binding.utcProgressBar.setBackgroundColor(getColor(R.color.calling_list_isMyCall_color));
                } else {
                    binding.utcProgressBar.setBackgroundColor(getColor(R.color.progresss_bar_back_color));
                }
                binding.utcProgressBar.setProgress((int) ((aLong / 1000) % 15));
            }
        });

        //Add floating buttons
        InitFloatView();



        //Extract the grids from the callsign-to-grid map
        for (Map.Entry<String, String> entry : GeneralVariables.callsignAndGrids.entrySet()) {
            trackerMap.markGrid(entry.getValue(), TrackerMap.GridMode.QSX);
        }

        //Observe the callsign-to-grid map and add new entries
        GeneralVariables.mutableNewGrid.observe(this, new Observer<String>() {
            @Override
            public void onChanged(String s) {
                if (!trackerMap.markGrid(s, TrackerMap.GridMode.QSX)) {
                    ToastMessage.show(String.format(GeneralVariables.getStringFromResource(
                            R.string.grid_tracker_new_grid), s));
                }
            }
        });

        //Get grids worked before
        mainViewModel.databaseOpr.getQsoGridQuery(new DatabaseOpr.OnGetQsoGrids() {
            @Override
            public void onAfterQuery(HashMap<String, Boolean> grids) {
                for (Map.Entry<String, Boolean> entry : grids.entrySet()) {
                    trackerMap.markGrid(entry.getKey()
                            , entry.getValue() ? TrackerMap.GridMode.QSL : TrackerMap.GridMode.QSO);
                }
            }
        });

        //Close message panel button
        binding.closeMessageImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                closeMessages();
            }
        });
        //Open message panel button
        binding.openMessagesImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                openMessage();
            }
        });
        trackerMap.initMap(GeneralVariables.getMyMaidenheadGrid());
        initAzimuthalMap();
        showMap(radio.yl3ask.ft8yl.map.OutlineSource.ID); // until the saved choice loads

        qslRecordList.observe(this, new Observer<ArrayList<QSLRecordStr>>() {
            @Override
            public void onChanged(ArrayList<QSLRecordStr> qslRecordStrs) {
                for (QSLRecordStr record : qslRecordStrs) {
                    //todo very large data sets may hang or OOM
                    drawMessage(record);//draw each message on the map
                }
                trackerMap.refresh();
            }
        });

        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                closeMessages();
                closeConfigBar();
                doAfterCreate();
            }
        }, 1000);

        setContentView(binding.getRoot());
    }


    private void drawMessage(QSLRecordStr recordStr) {
        if (recordStr.getMy_gridsquare().equals("") || recordStr.getGridsquare().equals("")) return;
        binding.getRoot().post(() -> trackerMap.addRecord(recordStr));
    }

    private void setShowTipsSwitchClickerListener() {

        binding.trackerShowQsxSwitch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                trackerMap.hidePopups();
                if (binding.trackerShowQsxSwitch.isChecked()) {
                    binding.trackerShowQsxSwitch.setText(GeneralVariables.getStringFromResource(
                            R.string.tracker_show_qsx_tips));
                } else {
                    binding.trackerShowQsxSwitch.setText(GeneralVariables.getStringFromResource(
                            R.string.tracker_hide_qsx_tips));
                }
                trackerMap.setShowQSX(binding.trackerShowQsxSwitch.isChecked());
                writeConfig(DataConfigShowQsx, binding.trackerShowQsxSwitch.isChecked() ? "1" : "0");
            }
        });

        binding.trackerShowCqSwitch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                trackerMap.hidePopups();
                if (binding.trackerShowCqSwitch.isChecked()) {
                    binding.trackerShowCqSwitch.setText(GeneralVariables.getStringFromResource(
                            R.string.tracker_show_cq_tips));
                } else {
                    binding.trackerShowCqSwitch.setText(GeneralVariables.getStringFromResource(
                            R.string.tracker_hide_cq_tips));
                }
                trackerMap.setShowCQ(binding.trackerShowCqSwitch.isChecked());
                writeConfig(DataConfigShowCQ, binding.trackerShowCqSwitch.isChecked() ? "1" : "0");

            }
        });
    }

    /**
     * Set up display mode actions
     */
    private void setTipsRadioGroupClickerListener() {
        View.OnClickListener listener = new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (binding.tipsAllRadioButton.isChecked()) {
                    trackerMap.setShowTipsMode(TrackerMap.ShowTipsMode.ALL);
                    writeConfig(DataConfigShowMode, "0");
                }
                if (binding.tipsNewRadioButton.isChecked()) {
                    trackerMap.setShowTipsMode(TrackerMap.ShowTipsMode.NEW);
                    writeConfig(DataConfigShowMode, "1");
                }
                if (binding.tipsNoneRadioButton.isChecked()) {
                    trackerMap.setShowTipsMode(TrackerMap.ShowTipsMode.NONE);
                    binding.trackerShowQsxSwitch.setVisibility(View.GONE);
                    binding.trackerShowCqSwitch.setVisibility(View.GONE);
                    writeConfig(DataConfigShowMode, "2");
                } else {
                    binding.trackerShowQsxSwitch.setVisibility(View.VISIBLE);
                    binding.trackerShowCqSwitch.setVisibility(View.VISIBLE);
                }
            }
        };
        binding.tipsAllRadioButton.setOnClickListener(listener);
        binding.tipsNewRadioButton.setOnClickListener(listener);
        binding.tipsNoneRadioButton.setOnClickListener(listener);

        View.OnClickListener barListener = new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                closeConfigBar();
            }
        };
        binding.closeTIpsImageView.setOnClickListener(barListener);
        binding.trackerInfoModeTextView.setOnClickListener(barListener);

    }

    private void openConfigBar() {
        if (!configBarIsClose) return;
        configBarIsClose = false;
        ObjectAnimator openConfigAnimator = ObjectAnimator.ofFloat(binding.trackerConfigLayout
                , "translationY", 0);
        //openConfigAnimator.setDuration(500);
        openConfigAnimator.setFloatValues(binding.trackerConfigLayout.getHeight() + 10, 0);
        openConfigAnimator.start();
    }

    private void closeConfigBar() {
        if (configBarIsClose) return;
        configBarIsClose = true;
        ObjectAnimator openConfigAnimator = ObjectAnimator.ofFloat(binding.trackerConfigLayout
                , "translationY", 0);
        //openConfigAnimator.setDuration(500);
        openConfigAnimator.setFloatValues(0, binding.trackerConfigLayout.getHeight() + 100);
        openConfigAnimator.start();
    }

    /**
     * Close the message panel
     */
    private void openMessage() {
        if (!messageListIsClose) return;
        messageListIsClose = false;
        ObjectAnimator openMessageAnimator = ObjectAnimator.ofFloat(binding.callingListConstraintLayout
                , "translationX", 0);
        //openMessageAnimator.setDuration(500);
        openMessageAnimator.setFloatValues(-binding.callingListConstraintLayout.getWidth() - 10, 0);

        AnimatorSet animatorSet = new AnimatorSet();
        animatorSet.playTogether(openMessageAnimator);
        animatorSet.addListener(new Animator.AnimatorListener() {
            @Override
            public void onAnimationStart(Animator animator) {
                binding.openMessagesImageButton.setVisibility(View.GONE);
                binding.azimuthalMap.setLeftInset(binding.callingListConstraintLayout.getRight());
            }

            @Override
            public void onAnimationEnd(Animator animator) {
                binding.closeMessageImageButton.setVisibility(View.VISIBLE);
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

    /**
     * Close the message panel with animation
     */
    private void closeMessages() {
        if (messageListIsClose) return;
        messageListIsClose = true;
        ObjectAnimator closeMessageAnimator = ObjectAnimator.ofFloat(binding.callingListConstraintLayout
                , "translationX", 0);
        //closeMessageAnimator.setDuration(500);
        closeMessageAnimator.setFloatValues(0, -binding.callingListConstraintLayout.getWidth() - 10);

        AnimatorSet animatorSet = new AnimatorSet();
        animatorSet.playTogether(closeMessageAnimator);
        animatorSet.addListener(new Animator.AnimatorListener() {
            @Override
            public void onAnimationStart(Animator animator) {
                binding.closeMessageImageButton.setVisibility(View.GONE);
                binding.azimuthalMap.setLeftInset(0);
            }

            @Override
            public void onAnimationEnd(Animator animator) {
                binding.openMessagesImageButton.setVisibility(View.VISIBLE);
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


    /**
     * Add floating buttons
     */

    private void InitFloatView() {
        floatView = new FloatView(this, 32);

        binding.trackConstraint.addView(floatView);
        floatView.setButtonMargin(0);
        floatView.setFloatBoard(FloatView.FLOAT_BOARD.RIGHT);

        floatView.setButtonBackgroundResourceId(R.drawable.float_button_style);

        transButton = floatView.addButton(R.id.grid_tracker_trans, "grid_tracker_trans"
                , R.drawable.lucide_circle_stop
                , new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        // ft8TransmitSignal may not be initialized yet
                        if (mainViewModel.ft8TransmitSignal == null) return;
                        //If
                        if (!mainViewModel.ft8TransmitSignal.isActivated()) {
                            //mainViewModel.ft8TransmitSignal.restTransmitting();
							mainViewModel.ft8TransmitSignal.restTransmittingAndChangeSeq();
                        }
                        mainViewModel.ft8TransmitSignal.setActivated(!mainViewModel.ft8TransmitSignal.isActivated());
                        GeneralVariables.resetLaunchSupervision();//reset launch supervision
                    }
                });


        //Buttons are added dynamically; prefer static IDs, defined in values/float_button_ids.xml

        floatView.addButton(R.id.float_freq, "float_freq", R.drawable.lucide_sliders_horizontal
                , new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        new FreqDialog(binding.trackConstraint.getContext(), mainViewModel).show();
                    }
                });

        floatView.addButton(R.id.set_volume, "set_volume", R.drawable.lucide_volume_2
                , new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        new SetVolumeDialog(binding.trackConstraint.getContext(), mainViewModel).show();
                    }
                });
		floatView.addButton(R.id.grid_tracker_config, "grid_tracker_config"
                , R.drawable.lucide_settings
                , new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        if (configBarIsClose) {
                            openConfigBar();
                        } else {
                            closeConfigBar();
                        }
                    }
                });


        //Observe the transmit state button; with null check
        Observer<Boolean> transmittingObserver = new Observer<Boolean>() {
            @Override
            public void onChanged(Boolean aBoolean) {
                // ft8TransmitSignal may not be initialized yet
                if (mainViewModel.ft8TransmitSignal == null) return;

                if (mainViewModel.ft8TransmitSignal.isActivated()) {
                    binding.trackerTargetTextView.setVisibility(View.VISIBLE);
                } else {
                    binding.trackerTargetTextView.setVisibility(View.GONE);
                }

                if (mainViewModel.ft8TransmitSignal.isTransmitting()) {
                    transButton.setImageResource(R.drawable.lucide_send_alert);
                    transButton.setAnimation(AnimationUtils.loadAnimation(getBaseContext(), R.anim.view_blink));
                } else {
                    //Transmit state requires the recorder to be running too
                    if (mainViewModel.ft8TransmitSignal.isActivated() && mainViewModel.hamRecorder.isRunning()) {
                        transButton.setImageResource(R.drawable.lucide_send);
                    } else {
                        transButton.setImageResource(R.drawable.lucide_circle_stop);
                    }
                    transButton.setAnimation(null);
                }

            }
        };

        //Show the current target callsign and transmit state; bind late via coreInitialized
        mainViewModel.coreInitialized.observe(this, ready -> {
            if (Boolean.TRUE.equals(ready) && mainViewModel.ft8TransmitSignal != null) {
                mainViewModel.ft8TransmitSignal.mutableToCallsign.observe(this, new Observer<TransmitCallsign>() {
                    @Override
                    public void onChanged(TransmitCallsign transmitCallsign) {
                        binding.trackerTargetTextView.setText(String.format(
                                GeneralVariables.getStringFromResource(R.string.target_callsign)
                                , transmitCallsign.callsign));
                    }
                });
                //Show transmit state
                mainViewModel.ft8TransmitSignal.mutableIsTransmitting.observe(this, transmittingObserver);
                mainViewModel.ft8TransmitSignal.mutableIsActivated.observe(this, transmittingObserver);
            }
        });

        floatView.initLocation();
    }

    /**
     * Write a config value to the database
     *
     * @param KeyName key
     * @param Value   value
     */
    /** The map button: base map (outlines or plain) and day/night shading. */
    private void initAzimuthalMap() {
        mufOverlay = new MufOverlay(this, binding.azimuthalMap);
        // The message list covers the map's left side while open; centre the map beside it.
        binding.callingListConstraintLayout.post(() -> binding.azimuthalMap.setLeftInset(
                messageListIsClose ? 0 : binding.callingListConstraintLayout.getRight()));
        spotFeed = new SpotFeed(trackerMap::setSpots);
        // Our transmissions are never decoded by us: draw them from the transmit row.
        mainViewModel.transmitRow.observe(this, row -> {
            if (row != null) trackerMap.addTransmission(row, mainViewModel.databaseOpr);
        });
        GeneralVariables.mutableBandChange.observe(this, index -> {
            mufOverlay.refresh();
            if (spotsOn && spotFeed != null) spotFeed.start(); // follows the new band
        });
        binding.mapRecenterButton.setOnClickListener(view -> binding.azimuthalMap.recenter());
        binding.mapSourceButton.setOnClickListener(view -> {
            android.widget.PopupMenu menu = new android.widget.PopupMenu(this, view);
            menu.getMenu().add(0, 1, 1, R.string.tracker_map_outlines);
            menu.getMenu().add(0, 2, 2, R.string.tracker_map_plain);
            menu.getMenu().add(1, 3, 3, R.string.tracker_map_day_night).setCheckable(true)
                    .setChecked(binding.azimuthalMap.isDayNight());
            menu.getMenu().add(1, 4, 4, R.string.tracker_map_muf).setCheckable(true)
                    .setChecked(mufOverlay.isEnabled());
            menu.getMenu().add(1, 5, 5, R.string.tracker_map_spots).setCheckable(true).setChecked(spotsOn);
            menu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 5) {
                    setSpots(!spotsOn);
                    writeConfig(DataConfigSpots, spotsOn ? "1" : "0");
                    return true;
                }
                if (item.getItemId() == 4) {
                    boolean on = !mufOverlay.isEnabled();
                    mufOverlay.setEnabled(on);
                    writeConfig(DataConfigMuf, on ? "1" : "0");
                    return true;
                }
                if (item.getItemId() == 3) {
                    boolean on = !binding.azimuthalMap.isDayNight();
                    binding.azimuthalMap.setDayNight(on);
                    writeConfig(DataConfigDayNight, on ? "1" : "0");
                    return true;
                }
                String choice = item.getItemId() == 2 ? radio.yl3ask.ft8yl.map.PlainSource.ID
                        : radio.yl3ask.ft8yl.map.OutlineSource.ID;
                showMap(choice);
                writeConfig(DataConfigMapSource, choice);
                return true;
            });
            menu.show();
        });
    }

    /** PSK Reporter spots on the map, with the feed's credit; connected only while shown. */
    private void setSpots(boolean on) {
        spotsOn = on;
        binding.azimuthalMap.setLegend(1, on ? getString(R.string.tracker_spots_credit) : null);
        if (on && isResumed) {
            spotFeed.start();
        } else {
            spotFeed.stop();
            trackerMap.setSpots(new ArrayList<>());
        }
    }

    /** Outlines unless plain was chosen (an older "classic" choice also gets outlines). */
    private void showMap(String choice) {
        if (radio.yl3ask.ft8yl.map.PlainSource.ID.equals(choice)) {
            binding.azimuthalMap.setSource(new radio.yl3ask.ft8yl.map.PlainSource());
            binding.mapSourceButton.setText(R.string.tracker_map_plain);
        } else {
            binding.azimuthalMap.setSource(new radio.yl3ask.ft8yl.map.OutlineSource(this));
            binding.mapSourceButton.setText(R.string.tracker_map_outlines);
        }
    }

    private void writeConfig(String KeyName, String Value) {
        mainViewModel.databaseOpr.writeConfig(KeyName, Value, null);
    }

    private void readConfig() {
        OnAfterQueryConfig queryConfig = new OnAfterQueryConfig() {
            @Override
            public void doOnBeforeQueryConfig(String KeyName) {

            }

            @Override
            public void doOnAfterQueryConfig(String KeyName, String Value) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (KeyName.equalsIgnoreCase(DataConfigShowMode)) {
                            if (Value.equals("1")) {
                                trackerMap.setShowTipsMode(TrackerMap.ShowTipsMode.NEW);
                                binding.tipsNewRadioButton.setChecked(true);
                                binding.tipsNewRadioButton.callOnClick();
                            } else if (Value.equals("2")) {
                                trackerMap.setShowTipsMode(TrackerMap.ShowTipsMode.NONE);
                                binding.tipsNoneRadioButton.setChecked(true);
                                binding.tipsNoneRadioButton.callOnClick();
                            } else {
                                trackerMap.setShowTipsMode(TrackerMap.ShowTipsMode.ALL);
                                binding.tipsAllRadioButton.setChecked(true);
                                binding.tipsAllRadioButton.callOnClick();
                            }
                            //tipsAllRadioButton
                        }
                        if (KeyName.equalsIgnoreCase(DataConfigShowQsx)) {
                            trackerMap.setShowQSX(Value.equals("1"));
                            binding.trackerShowQsxSwitch.setChecked(Value.equals("1"));
                            binding.trackerShowQsxSwitch.callOnClick();
                        }
                        if (KeyName.equalsIgnoreCase(DataConfigMapSource)) showMap(Value);
                        if (KeyName.equalsIgnoreCase(DataConfigDayNight)) binding.azimuthalMap.setDayNight(!"0".equals(Value));
                        if (KeyName.equalsIgnoreCase(DataConfigMuf) && mufOverlay != null) mufOverlay.setEnabled(!"0".equals(Value));
                        if (KeyName.equalsIgnoreCase(DataConfigSpots) && spotFeed != null) setSpots(!"0".equals(Value));
                        if (KeyName.equalsIgnoreCase(DataConfigShowCQ)) {
                            trackerMap.setShowCQ(Value.equals("1"));
                            binding.trackerShowCqSwitch.setChecked(Value.equals("1"));
                            binding.trackerShowCqSwitch.callOnClick();
                        }
                    }
                });
            }
        };
        mainViewModel.databaseOpr.getConfigByKey(DataConfigShowMode, queryConfig);
        mainViewModel.databaseOpr.getConfigByKey(DataConfigShowQsx, queryConfig);
        mainViewModel.databaseOpr.getConfigByKey(DataConfigShowCQ, queryConfig);
        mainViewModel.databaseOpr.getConfigByKey(DataConfigMapSource, queryConfig);
        mainViewModel.databaseOpr.getConfigByKey(DataConfigDayNight, queryConfig);
        mainViewModel.databaseOpr.getConfigByKey(DataConfigMuf, queryConfig);
        mainViewModel.databaseOpr.getConfigByKey(DataConfigSpots, queryConfig);
    }

    /**
     * Call the sender immediately
     *
     * @param message message
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    private void doCallNow(Ft8Message message) {
        // ft8TransmitSignal may not be initialized yet
        if (mainViewModel.ft8TransmitSignal == null) return;
        //mainViewModel.addFollowCallsign(message.getCallsignFrom());
        if (!mainViewModel.ft8TransmitSignal.isActivated()) {
            mainViewModel.ft8TransmitSignal.setActivated(true);
            synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.add(message); } // add to the watched list
        }
        //Call the sender
        mainViewModel.ft8TransmitSignal.setTransmit(message.getFromCallTransmitCallsign()
                , 1, message.extraInfo);
        mainViewModel.ft8TransmitSignal.transmitNow();

        GeneralVariables.resetLaunchSupervision();//reset launch supervision
    }


    /**
     * Set up list swipe actions
     */
    private void initRecyclerViewAction() {
        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.ANIMATION_TYPE_DRAG
                , ItemTouchHelper.START | ItemTouchHelper.END) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder
                    , @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            //@RequiresApi(api = Build.VERSION_CODES.N)
            @SuppressLint("NotifyDataSetChanged")
            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                if (direction == ItemTouchHelper.START) {
                    Ft8Message message = callingListAdapter.getMessageByViewHolder(viewHolder);
                    if (message != null) {
                        //Cannot call ourselves
                        if (!message.getCallsignFrom().equals("<...>")
                                //&& !message.getCallsignFrom().equals(GeneralVariables.myCallsign)
                                && !GeneralVariables.checkIsMyCallsign(message.getCallsignFrom())
                                && !(message.i3 == 0 && message.n3 == 0)) {
                            doCallNow(message);
                        }
                    }
                    callingListAdapter.refresh();
                    //callingListAdapter.notifyItemChanged(viewHolder.getAdapterPosition());
                }
                if (direction == ItemTouchHelper.END) {//delete
                    callingListAdapter.deleteMessage(viewHolder.getAdapterPosition()); // notifies the removal itself
                }
            }


            @Override
            public void onChildDraw(@NonNull Canvas c, @NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, float dX, float dY, int actionState, boolean isCurrentlyActive) {
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive);
                Ft8Message message = callingListAdapter.getMessageByViewHolder(viewHolder);
                //Draw the call icon behind the swiped item
                final Drawable callIcon = ContextCompat.getDrawable(getBaseContext(), R.drawable.lucide_send_alert);
                final Drawable delIcon = ContextCompat.getDrawable(getBaseContext(), R.drawable.lucide_trash_2);
                final Drawable background = new ColorDrawable(Color.LTGRAY);

                if (message == null) {
                    return;
                }
                if (message.getCallsignFrom().equals("<...>")) {//no icon for messages that cannot be called
                    return;
                }
                Drawable icon;
                if (dX > 0) {
                    icon = delIcon;
                } else {
                    icon = callIcon;
                }
                View itemView = viewHolder.itemView;
                int iconMargin = (itemView.getHeight() - icon.getIntrinsicHeight()) / 2;
                int iconLeft, iconRight, iconTop, iconBottom;
                int backTop, backBottom, backLeft, backRight;
                backTop = itemView.getTop();
                backBottom = itemView.getBottom();
                iconTop = itemView.getTop() + (itemView.getHeight() - icon.getIntrinsicHeight()) / 2;
                iconBottom = iconTop + icon.getIntrinsicHeight();
                if (dX > 0) {
                    backLeft = itemView.getLeft();
                    backRight = itemView.getLeft() + (int) dX;
                    background.setBounds(backLeft, backTop, backRight, backBottom);
                    iconLeft = itemView.getLeft() + iconMargin;
                    iconRight = iconLeft + icon.getIntrinsicWidth();
                    icon.setBounds(iconLeft, iconTop, iconRight, iconBottom);
                } else if (dX < 0) {
                    backRight = itemView.getRight();
                    backLeft = itemView.getRight() + (int) dX;
                    background.setBounds(backLeft, backTop, backRight, backBottom);
                    iconRight = itemView.getRight() - iconMargin;
                    iconLeft = iconRight - icon.getIntrinsicWidth();
                    icon.setBounds(iconLeft, iconTop, iconRight, iconBottom);
                } else {
                    background.setBounds(0, 0, 0, 0);
                    icon.setBounds(0, 0, 0, 0);
                }
                background.draw(c);
                icon.draw(c);

            }
        }).attachToRecyclerView(binding.callMessagesRecyclerView);
    }


    /**
     * Menu selection
     *
     * @param item menu item
     * @return whether handled
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    @Override
    public boolean onContextItemSelected(@NonNull MenuItem item) {
        //Ft8Message ft8Message = (Ft8Message) item.getActionView().getTag();
        int position = (int) item.getActionView().getTag();
        Ft8Message ft8Message = callingListAdapter.getMessageByPosition(position);
        if (ft8Message == null) return super.onContextItemSelected(item);

        GeneralVariables.resetLaunchSupervision();//reset launch supervision
        // ft8TransmitSignal may not be initialized yet
        if (mainViewModel.ft8TransmitSignal == null) return super.onContextItemSelected(item);

        switch (item.getItemId()) {
            case 1://time slot opposite to the sender!
                Log.d(TAG, "Call: " + ft8Message.getCallsignTo());
                if (!mainViewModel.ft8TransmitSignal.isActivated()) {
                    mainViewModel.ft8TransmitSignal.setActivated(true);
                }
                mainViewModel.ft8TransmitSignal.setTransmit(ft8Message.getToCallTransmitCallsign()
                        , 1, ft8Message.extraInfo);
                mainViewModel.ft8TransmitSignal.transmitNow();
                break;

            case 3:
                Log.d(TAG, "Call: " + ft8Message.getCallsignFrom());
                doCallNow(ft8Message);
                break;

            case 4://reply
                Log.d(TAG, "Reply: " + ft8Message.getCallsignFrom());
                //mainViewModel.addFollowCallsign(ft8Message.getCallsignFrom());
                if (!mainViewModel.ft8TransmitSignal.isActivated()) {
                    mainViewModel.ft8TransmitSignal.setActivated(true);
                    synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.add(ft8Message); } // add to the watched list
                }
                //Call the sender
                mainViewModel.ft8TransmitSignal.setTransmit(ft8Message.getFromCallTransmitCallsign()
                        , -1, ft8Message.extraInfo);
                mainViewModel.ft8TransmitSignal.transmitNow();
                break;


        }

        return super.onContextItemSelected(item);
    }


    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        GeneralVariables.resetLaunchSupervision();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ToastMessage.attach(binding.getRoot(), null);
        if (mufOverlay != null) mufOverlay.start();
        isResumed = true;
        if (spotFeed != null) setSpots(spotsOn);
    }

    @Override
    protected void onPause() {
        ToastMessage.detach(binding.getRoot());
        super.onPause();
        if (mufOverlay != null) mufOverlay.stop();
        isResumed = false;
        if (spotFeed != null) spotFeed.stop();
    }
}