package radio.yl3ask.ft8yl.grid_tracker;

import radio.yl3ask.ft8yl.AppContext;
import radio.yl3ask.ft8yl.RadioState;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;
/**
 * The Map tab: live activity on an azimuthal map, or contacts from QSO Logs.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.database.DatabaseWork;




import android.annotation.SuppressLint;
import android.content.SharedPreferences;
import radio.yl3ask.ft8yl.ui.SettingsPanelDialog;
import radio.yl3ask.ft8yl.ui.LiquidTabBar;
import radio.yl3ask.ft8yl.ui.SplitPane;
import radio.yl3ask.ft8yl.databinding.TrackerSettingsBinding;
import radio.yl3ask.ft8yl.map.AzimuthalMapView;
import radio.yl3ask.ft8yl.map.OutlineSource;
import radio.yl3ask.ft8yl.map.PlainSource;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import radio.yl3ask.ft8yl.ui.SwipeActionRenderer;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.Observer;
import radio.yl3ask.ft8yl.RadioSession;

import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.MapFocusKt;
import radio.yl3ask.ft8yl.MapView;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.database.OnAfterQueryConfig;
import radio.yl3ask.ft8yl.databinding.ActivityGridTrackerMainBinding;
import radio.yl3ask.ft8yl.ft8transmit.TransmitCallsign;
import radio.yl3ask.ft8yl.log.QSLRecordStr;
import radio.yl3ask.ft8yl.ui.CallingListActions;
import radio.yl3ask.ft8yl.ui.CallingListAdapter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;




public class GridTrackerFragment extends Fragment {
    /** The map was once an activity: its private preferences file keeps the user's saved map. */
    static final String PREFS = "grid_tracker.GridTrackerMainActivity";
    private final ArrayList<DatabaseWork.Request> queries = new ArrayList<>();
    private static final String TAG = "GridTrackerFragment";
    private static final String DataConfigShowMode = "tracker_show_mode";
    private static final String DataConfigShowQsx = "tracker_show_qsx";
    private static final String DataConfigShowCQ = "tracker_show_cq";
    private static final String DataConfigMapSource = "tracker_map_source";
    private static final String DataConfigDayNight = "tracker_map_day_night";
    private static final String DataConfigMuf = "tracker_map_muf";
    private MufOverlay mufOverlay;
    private AuroraOverlay auroraOverlay;
    private static final String SPORADIC_E = "tracker_map_sporadic_e";
    private static final String AURORA = "tracker_map_aurora";

    private MainViewModel mainViewModel;
    private Context context; // the activity in dark mode, whatever the app's theme
    ActivityGridTrackerMainBinding binding; // null without a view
    TrackerMap trackerMap;

    private RecyclerView callMessagesRecyclerView;
    CallingListAdapter callingListAdapter;
    private static final String INFER_REPLIES = "inferReplies";
    private SettingsPanelDialog settings;
    SplitPane messages;


    @SuppressLint("NotifyDataSetChanged")
    protected void doAfterCreate() {
        //Set up the message list
        callingListAdapter.refresh(mainViewModel.decodeRows.getValue().committed);
        callMessagesRecyclerView.scrollToPosition(callingListAdapter.getItemCount() - 1);

        readConfig();

        radio.yl3ask.ft8yl.ui.StateFlows.observe(getViewLifecycleOwner(), mainViewModel.mapFocus.getState(),
                this::showFocus);
    }

    private DatabaseWork.Request logQuery;

    private boolean isLive() {
        return mainViewModel.mapFocus.getState().getValue() instanceof MapView.Live;
    }

    /**
     * Live activity, or only the contacts QSO Logs asked for until the banner is closed. Runs at each
     * start, so it always draws from a clean map.
     */
    private void showFocus(MapView focus) {
        if (logQuery != null) logQuery.cancel();
        logQuery = null;
        trackerMap.clearRecords();
        String title = MapFocusKt.mapViewTitle(context, focus);
        binding.mapBannerText.setText(title);
        binding.mapBanner.setVisibility(title == null ? View.GONE : View.VISIBLE);
        if (focus instanceof MapView.Live) {
            showPeriod(mainViewModel.getMapDecodes().getValue());
            trackerMap.setTransmission(mainViewModel.transmitRow.getValue(), mainViewModel.databaseOpr);
            return;
        }
        clearPeriod();
        trackerMap.setTransmission(null, mainViewModel.databaseOpr);
        if (focus instanceof MapView.Contact) {
            drawMessage(((MapView.Contact) focus).record);
        } else if (focus instanceof MapView.Logs) {
            MapView.Logs logs = (MapView.Logs) focus;
            logQuery = mainViewModel.databaseOpr.getQSLRecordByCallsign(true, 0, logs.key, logs.filter, records -> {
                //todo very large data sets may hang or OOM
                for (QSLRecordStr record : records) drawMessage(record);
            }, DatabaseWork::report);
        }
    }

    private SharedPreferences mapPreferences() {
        return requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        mainViewModel = RadioSession.host(this);
        // The map, its list and popups are drawn for a dark background.
        ContextThemeWrapper dark = new ContextThemeWrapper(requireActivity(), R.style.Theme_FT8YL);
        Configuration night = new Configuration();
        night.uiMode = Configuration.UI_MODE_NIGHT_YES;
        dark.applyOverrideConfiguration(night);
        context = dark;
        binding = ActivityGridTrackerMainBinding.inflate(LayoutInflater.from(context), container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        LifecycleOwner owner = getViewLifecycleOwner();

        trackerMap = new TrackerMap(context, binding.azimuthalMap, binding.pathFlow, binding.azimuthalPopups, mainViewModel);


        callMessagesRecyclerView = binding.callMessagesRecyclerView;
        callingListAdapter = new CallingListAdapter(context, mainViewModel
                , mainViewModel::removeDecode, CallingListAdapter.ShowMode.TRACKER);
        callMessagesRecyclerView.setLayoutManager(new LinearLayoutManager(context));
        callMessagesRecyclerView.setAdapter(callingListAdapter);
        radio.yl3ask.ft8yl.ui.EmptyLogo.behind(callMessagesRecyclerView, () -> true);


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
                    messages.close();
                }
            }
        });
        //Message list swipe, for quick calling
        initRecyclerViewAction();

        mainViewModel.getMapDecodes().observe(owner, this::showPeriod);
        radio.yl3ask.ft8yl.ui.StateFlows.observe(owner, mainViewModel.decodeRows, rows -> {
                callingListAdapter.refresh(rows.committed);
                if (callMessagesRecyclerView.computeVerticalScrollRange()
                        - callMessagesRecyclerView.computeVerticalScrollExtent()
                        - callMessagesRecyclerView.computeVerticalScrollOffset() < 500) {
                    callMessagesRecyclerView.scrollToPosition(callingListAdapter.getItemCount() - 1);
                }
        });


        //Transmit message box animation
        binding.transmittingMessageTextView.setAnimation(AnimationUtils.loadAnimation(context
                , R.anim.view_blink));
        //Observe transmit state; bind late via coreInitialized in case ft8TransmitSignal is not initialized yet
        mainViewModel.coreInitialized.observe(owner, ready -> {
            if (Boolean.TRUE.equals(ready) && mainViewModel.ft8TransmitSignal != null) {
                mainViewModel.ft8TransmitSignal.mutableIsTransmitting.observe(owner,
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
                mainViewModel.ft8TransmitSignal.mutableTransmittingMessage.observe(owner,
                        new Observer<String>() {
                            @Override
                            public void onChanged(String s) {
                                binding.transmittingMessageTextView.setText(s);
                            }
                        });
            }
        });


        observeTarget();

        //Extract the grids from the callsign-to-grid map
        for (Map.Entry<String, String> entry : GeneralVariables.callsignAndGrids.entrySet()) {
            trackerMap.markGrid(entry.getValue(), TrackerMap.GridMode.QSX);
        }

        //Observe the callsign-to-grid map and add new entries
        GeneralVariables.mutableNewGrid.observe(owner, grid -> trackerMap.markGrid(grid, TrackerMap.GridMode.QSX));

        //Get grids worked before
        queries.add(mainViewModel.databaseOpr.getQsoGridQuery(new DatabaseOpr.OnGetQsoGrids() {
            @Override
            public void onAfterQuery(HashMap<String, Boolean> grids) {
                for (Map.Entry<String, Boolean> entry : grids.entrySet()) {
                    trackerMap.markGrid(entry.getKey()
                            , entry.getValue() ? TrackerMap.GridMode.QSL : TrackerMap.GridMode.QSO);
                }
            }
        }));

        trackerMap.initMap(preferences().myMaidenheadGrid);
        binding.azimuthalMap.restoreViewport(mapPreferences());
        initAzimuthalMap();
        bindDots(binding.cqDots, "cqDots", true);
        bindDots(binding.qsoDots, "qsoDots", false);
        showMap(radio.yl3ask.ft8yl.map.OutlineSource.ID); // until the saved choice loads

        // The pane reports its size later, when the view may already be gone: no binding in there.
        AzimuthalMapView mapView = binding.azimuthalMap;
        SplitPane.Room notice = besideTabBar(MapNotice.bind(binding, mapPreferences()));
        SplitPane.Room banner = SplitPane.margins(binding.mapBanner);
        binding.mapBannerClose.setOnClickListener(v -> mainViewModel.mapFocus.showLive());
        messages = new SplitPane("tracker.messages", binding.callingListConstraintLayout,
                R.string.tracker_open_messages, R.string.tracker_close_messages, false,
                (start, end, bottom) -> {
                    mapView.setInsets(end, bottom);
                    banner.give(0, end, 0);
                    notice.give(start, end, bottom);
                },
                java.util.Arrays.asList(binding.trackerSampleLayout, binding.trackerTargetTextView,
                        binding.gridMessageLayout, binding.transmittingLayout),
                0f, false);
        doAfterCreate();
    }


    /**
     * In landscape the tab bar rests over the map: the notice keeps to the left of it, or to its right
     * when the operator has dragged the bar to the left. Portrait has the full width.
     */
    private SplitPane.Room besideTabBar(SplitPane.Room notice) {
        if (getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE) return notice;
        LiquidTabBar bar = requireActivity().findViewById(R.id.nav_view);
        int widest = Math.round(320 * getResources().getDisplayMetrics().density);
        int[] room = new int[3];
        SplitPane.Room place = (start, end, bottom) -> {
            room[0] = start;
            room[1] = end;
            room[2] = bottom;
            kotlin.Pair<Float, Float> span = bar.restingSpan();
            int left = Math.round(span.getFirst()), right = Math.round(span.getSecond());
            boolean fits = left - start >= bar.getWidth() - end - right || left - start >= widest;
            int from = fits ? start : right;
            int to = Math.min(from + widest, fits ? left : bar.getWidth() - end);
            notice.give(from, bar.getWidth() - to, bottom);
        };
        // The operator can drag the bar along the edge while the map is open.
        radio.yl3ask.ft8yl.ui.StateFlows.observe(getViewLifecycleOwner(), AppContext.layout().getTabDrop(),
                dropped -> { if (bar.getWidth() > 0) place.give(room[0], room[1], room[2]); });
        return place;
    }

    private void bindDots(android.widget.CheckBox button, String key, boolean cq) {
        android.content.SharedPreferences prefs = mapPreferences();
        boolean visible = prefs.getBoolean(key, true);
        button.setChecked(visible);
        button.setAlpha(visible ? 1f : 0.4f);
        trackerMap.setDots(cq, visible);
        button.setOnCheckedChangeListener((control, checked) -> {
            control.setAlpha(checked ? 1f : 0.4f);
            trackerMap.setDots(cq, checked);
            prefs.edit().putBoolean(key, checked).apply();
        });
    }

    private Ft8Message displayedPeriod;
    // Not the view's queue: onDestroyView runs after the view has left the window, and by then
    // View.removeCallbacks no longer reaches what it posted.
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable expirePeriod = this::checkPeriodExpiry;

    private void clearPeriod() {
        main.removeCallbacks(expirePeriod);
        displayedPeriod = null;
        trackerMap.clearDecodes();
        binding.gridMessageTextView.setText(getString(R.string.tracker_decoded_new, 0));
    }

    // Recheck at expiry because TX can start after the previous receive batch was drawn.
    private void checkPeriodExpiry() {
        if (displayedPeriod == null) return;
        long remaining = remainingPeriodMs(displayedPeriod);
        if (remaining > 0) main.postDelayed(expirePeriod, remaining);
        else clearPeriod();
    }

    private long remainingPeriodMs(Ft8Message first) {
        boolean ft4 = first.signalFormat == radio.yl3ask.ft8yl.FT8Common.FT4_MODE;
        RadioState state = RadioState.current();
        if (state.phoneMode || first.band != state.band || ft4 != state.isFT4) return 0;
        long slot = ft4 ? 7500L : 15000L;
        long start = first.getSlotStartUtc();
        long age = radio.yl3ask.ft8yl.timer.UtcTimer.getSystemTime() - start;
        if (age < 0) return 0;
        // Allow the next RX decoder to finish. A real result, including zero messages,
        // always replaces the display immediately. The timeout covers stopped capture.
        long lifetime = mainViewModel.wasMapTransmitSlot(start + slot) ? 3 * slot + 2000 : 2 * slot;
        return lifetime - age;
    }

    private void showPeriod(ArrayList<Ft8Message> messages) {
        if (!isLive()) return;
        clearPeriod();
        if (messages == null || messages.isEmpty()) return;
        Ft8Message first = messages.get(0);
        long remaining = remainingPeriodMs(first);
        if (remaining <= 0) return;
        displayedPeriod = first;
        Long duration = mainViewModel.getDecodeDurationMs().getValue();
        String count = getString(R.string.tracker_decoded_new, messages.size());
        binding.gridMessageTextView.setText(duration == null ? count
                : count + "\n" + getString(R.string.decoding_takes_milliseconds, duration));
        for (Ft8Message message : messages) trackerMap.addMessage(message, mainViewModel.databaseOpr);
        trackerMap.showPopups();
        main.postDelayed(expirePeriod, remaining);
    }

    private void drawMessage(QSLRecordStr recordStr) {
        if (recordStr.getMy_gridsquare().equals("") || recordStr.getGridsquare().equals("")) return;
        trackerMap.addRecord(recordStr);
    }

    public void openSettings() {
        if (settings != null || binding == null) return;
        // Not the dark context: an AppCompat dialog resets the one it is given to the app's theme.
        SettingsPanelDialog dialog = new SettingsPanelDialog(requireActivity(), R.string.tracker_map_settings);
        settings = dialog;
        TrackerSettingsBinding panel = TrackerSettingsBinding.inflate(LayoutInflater.from(requireActivity()));
        dialog.setBody(panel.getRoot());
        dialog.setOnDismissListener(ignored -> settings = null);

        SharedPreferences prefs = mapPreferences();
        panel.baseMap.check(PlainSource.ID.equals(binding.azimuthalMap.getSource().id())
                ? R.id.plain : R.id.outlines);
        panel.dayNight.setChecked(binding.azimuthalMap.isDayNight());
        panel.aurora.setChecked(auroraOverlay.isEnabled());
        panel.aurora.setOnCheckedChangeListener((button, on) -> {
            auroraOverlay.setEnabled(on);
            prefs.edit().putBoolean(AURORA, on).apply();
        });
        panel.sporadicE.setChecked(mufOverlay.isEsEnabled());
        panel.sporadicE.setOnCheckedChangeListener((button, on) -> {
            mufOverlay.setEsEnabled(on);
            prefs.edit().putBoolean(SPORADIC_E, on).apply();
        });
        panel.muf.setChecked(mufOverlay.isEnabled());
        panel.spots.setChecked(preferences().mapSpots);
        panel.infer.setChecked(prefs.getBoolean(INFER_REPLIES, true));
        panel.cqTips.setChecked(trackerMap.showCQ);
        panel.pathTips.setChecked(trackerMap.showQSX);
        panel.tips.check(trackerMap.tipsMode == TrackerMap.ShowTipsMode.ALL ? R.id.allTips
                : trackerMap.tipsMode == TrackerMap.ShowTipsMode.NEW ? R.id.newTips : R.id.noTips);
        updateTipControls(panel);

        panel.baseMap.addOnButtonCheckedListener((group, id, checked) -> {
            if (!checked) return;
            String source = id == R.id.plain ? PlainSource.ID : OutlineSource.ID;
            showMap(source);
            writeConfig(DataConfigMapSource, source);
        });
        panel.dayNight.setOnCheckedChangeListener((button, on) -> {
            binding.azimuthalMap.setDayNight(on);
            writeConfig(DataConfigDayNight, on ? "1" : "0");
        });
        panel.muf.setOnCheckedChangeListener((button, on) -> {
            mufOverlay.setEnabled(on);
            writeConfig(DataConfigMuf, on ? "1" : "0");
        });
        panel.spots.setOnCheckedChangeListener((button, on) -> settings().setMapSpots(on));
        panel.infer.setOnCheckedChangeListener((button, on) -> {
            binding.pathFlow.setShowInferred(on);
            prefs.edit().putBoolean(INFER_REPLIES, on).apply();
        });
        panel.tips.addOnButtonCheckedListener((group, id, checked) -> {
            if (!checked) return;
            trackerMap.setShowTipsMode(id == R.id.allTips ? TrackerMap.ShowTipsMode.ALL
                    : id == R.id.newTips ? TrackerMap.ShowTipsMode.NEW : TrackerMap.ShowTipsMode.NONE);
            updateTipControls(panel);
            writeConfig(DataConfigShowMode, id == R.id.allTips ? "0" : id == R.id.newTips ? "1" : "2");
        });
        panel.cqTips.setOnCheckedChangeListener((button, on) -> {
            trackerMap.setShowCQ(on);
            writeConfig(DataConfigShowCQ, on ? "1" : "0");
        });
        panel.pathTips.setOnCheckedChangeListener((button, on) -> {
            trackerMap.setShowQSX(on);
            writeConfig(DataConfigShowQsx, on ? "1" : "0");
        });

        dialog.show();
    }

    private static void updateTipControls(TrackerSettingsBinding panel) {
        int visibility = panel.noTips.isChecked() ? View.GONE : View.VISIBLE;
        panel.cqTips.setVisibility(visibility);
        panel.pathTips.setVisibility(visibility);
    }

    /** Show the current target callsign while transmitting is enabled; bind late via coreInitialized. */
    private void observeTarget() {
        LifecycleOwner owner = getViewLifecycleOwner();
        mainViewModel.coreInitialized.observe(owner, ready -> {
            if (!Boolean.TRUE.equals(ready) || mainViewModel.ft8TransmitSignal == null) return;
            mainViewModel.ft8TransmitSignal.mutableToCallsign.observe(owner, (Observer<TransmitCallsign>) to ->
                    binding.trackerTargetTextView.setText(String.format(
                            GeneralVariables.getStringFromResource(R.string.target_callsign), to.callsign)));
            mainViewModel.ft8TransmitSignal.mutableIsActivated.observe(owner, (Observer<Boolean>) activated ->
                    binding.trackerTargetTextView.setVisibility(
                            Boolean.TRUE.equals(activated) ? View.VISIBLE : View.GONE));
        });
    }

    private void initAzimuthalMap() {
        LifecycleOwner owner = getViewLifecycleOwner();
        auroraOverlay = new AuroraOverlay(binding.azimuthalMap);
        auroraOverlay.setEnabled(mapPreferences().getBoolean(AURORA, false));
        mufOverlay = new MufOverlay(context, binding.azimuthalMap);
        mufOverlay.setEsEnabled(mapPreferences().getBoolean(SPORADIC_E, false));
        radio.yl3ask.ft8yl.ui.StateFlows.observe(owner, settings().getMapSpots(), this::showSpots);
        // Our transmissions are never decoded by us: draw them from the transmit row.
        mainViewModel.transmitRow.observe(owner, row -> {
            if (isLive()) trackerMap.setTransmission(row, mainViewModel.databaseOpr);
        });
        // Only a dial the radio confirmed changes the band; replays and pending requests do not.
        long[] shownHz = {mainViewModel.bands.getCurrent().confirmedHz};
        radio.yl3ask.ft8yl.ui.StateFlows.observe(owner, mainViewModel.bands.getStates(), state -> {
            if (state.confirmedHz == shownHz[0]) return;
            shownHz[0] = state.confirmedHz;
            mufOverlay.refresh();
        });
        binding.mapRecenterButton.setOnClickListener(view -> binding.azimuthalMap.recenter());
        binding.pathFlow.setShowInferred(mapPreferences().getBoolean(INFER_REPLIES, true));
    }

    /** PSK Reporter spots on the map, with the feed's credit. Runs at each start; onStop detaches. */
    private void showSpots(boolean on) {
        binding.azimuthalMap.setLegend(1, on ? getString(R.string.tracker_spots_credit) : null);
        mainViewModel.spotFeed.setListener(on ? trackerMap::setSpots : null);
        if (!on) trackerMap.setSpots(new ArrayList<>());
    }

    /** Outlines unless plain was chosen (an older "classic" choice also gets outlines). */
    private void showMap(String choice) {
        if (binding.azimuthalMap.getSource().id().equals(choice)) return;
        if (radio.yl3ask.ft8yl.map.PlainSource.ID.equals(choice)) {
            binding.azimuthalMap.setSource(new radio.yl3ask.ft8yl.map.PlainSource());
        } else {
            binding.azimuthalMap.setSource(new radio.yl3ask.ft8yl.map.OutlineSource(context));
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
                requireActivity().runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (binding == null) return;
                        if (KeyName.equalsIgnoreCase(DataConfigShowMode)) {
                            trackerMap.setShowTipsMode("1".equals(Value) ? TrackerMap.ShowTipsMode.NEW
                                    : "2".equals(Value) ? TrackerMap.ShowTipsMode.NONE : TrackerMap.ShowTipsMode.ALL);
                        }
                        if (KeyName.equalsIgnoreCase(DataConfigShowQsx)) trackerMap.setShowQSX("1".equals(Value));
                        if (KeyName.equalsIgnoreCase(DataConfigMapSource)) showMap(Value);
                        if (KeyName.equalsIgnoreCase(DataConfigDayNight)) binding.azimuthalMap.setDayNight(!"0".equals(Value));
                        if (KeyName.equalsIgnoreCase(DataConfigMuf) && mufOverlay != null) mufOverlay.setEnabled(!"0".equals(Value));
                        if (KeyName.equalsIgnoreCase(DataConfigShowCQ)) {
                            trackerMap.setShowCQ(Value.equals("1"));
                        }
                    }
                });
            }
        };
        queries.add(mainViewModel.databaseOpr.getConfigByKey(DataConfigShowMode, queryConfig));
        queries.add(mainViewModel.databaseOpr.getConfigByKey(DataConfigShowQsx, queryConfig));
        queries.add(mainViewModel.databaseOpr.getConfigByKey(DataConfigShowCQ, queryConfig));
        queries.add(mainViewModel.databaseOpr.getConfigByKey(DataConfigMapSource, queryConfig));
        queries.add(mainViewModel.databaseOpr.getConfigByKey(DataConfigDayNight, queryConfig));
        queries.add(mainViewModel.databaseOpr.getConfigByKey(DataConfigMuf, queryConfig));
    }

    /**
     * Call the sender immediately
     *
     * @param message message
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    private void doCallNow(Ft8Message message) {
        mainViewModel.calls.callSender(message);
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
                                //&& !message.getCallsignFrom().equals(preferences().myCallsign)
                                && !GeneralVariables.checkIsMyCallsign(message.getCallsignFrom())
                                && !(message.i3 == 0 && message.n3 == 0)) {
                            doCallNow(message);
                        }
                    }
                    callingListAdapter.refresh(mainViewModel.decodeRows.getValue().committed);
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
                final Drawable callIcon = ContextCompat.getDrawable(context, R.drawable.lucide_send_alert);
                final Drawable delIcon = ContextCompat.getDrawable(context, R.drawable.lucide_trash_2);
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
                SwipeActionRenderer.draw(c, itemView, dX, background, icon);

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
        Ft8Message ft8Message = callingListAdapter.getMenuMessage(position);
        if (ft8Message == null) return super.onContextItemSelected(item);

        switch (item.getItemId()) {
            case 1://time slot opposite to the sender!
                Log.d(TAG, "Call: " + ft8Message.getCallsignTo());
                mainViewModel.calls.callTarget(ft8Message);
                break;

            case 3:
                Log.d(TAG, "Call: " + ft8Message.getCallsignFrom());
                doCallNow(ft8Message);
                break;

            case 4://reply
                Log.d(TAG, "Reply: " + ft8Message.getCallsignFrom());
                mainViewModel.calls.reply(ft8Message);
                break;

            default:
                CallingListActions.onLookupItemSelected(this, mainViewModel, item.getItemId(), ft8Message);
                break;

        }

        return super.onContextItemSelected(item);
    }


    @Override
    public void onResume() {
        super.onResume();
        auroraOverlay.start();
        mufOverlay.start();
    }

    @Override
    public void onPause() {
        binding.azimuthalMap.saveViewport(mapPreferences());
        auroraOverlay.stop();
        mufOverlay.stop();
        super.onPause();
    }

    @Override
    public void onStop() {
        mainViewModel.spotFeed.setListener(null);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        for (DatabaseWork.Request query : queries) query.cancel();
        queries.clear();
        if (logQuery != null) logQuery.cancel();
        if (settings != null) settings.dismiss();
        main.removeCallbacks(expirePeriod);
        displayedPeriod = null;
        auroraOverlay.close();
        mufOverlay.close();
        binding = null;
        super.onDestroyView();
    }
}
