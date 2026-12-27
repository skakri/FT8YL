package radio.yl3ask.ft8yl.grid_tracker;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;

import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

import radio.yl3ask.ft8yl.MainActivity;
import radio.yl3ask.ft8yl.R;

/** The map as a tab of the main screen. Emulator only: it opens the app with its saved settings. */
public class MapTabTest {
    private final Instrumentation runner = InstrumentationRegistry.getInstrumentation();
    private MainActivity activity;

    private void await(String description, BooleanSupplier condition) {
        boolean[] ready = new boolean[1];
        for (int i = 0; i < 100; i++) {
            runner.runOnMainSync(() -> {
                MainActivity shown = resumed();
                if (shown != null) activity = shown; // a rotation may have rebuilt the screen
                ready[0] = condition.getAsBoolean();
            });
            if (ready[0]) return;
            SystemClock.sleep(100);
        }
        fail(description);
    }

    private static MainActivity resumed() {
        for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED))
            if (a instanceof MainActivity) return (MainActivity) a;
        return null;
    }

    private void awaitActivity(MainActivity previous) {
        await("MainActivity did not resume", () -> resumed() != null && activity != previous);
        await("Core did not start",
                () -> Boolean.TRUE.equals(activity.radioModel().coreInitialized.getValue()));
    }

    @Before public void open() {
        Context context = runner.getTargetContext();
        context.startActivity(new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        awaitActivity(null);
        openTab(R.id.menu_nav_calling_list);
    }

    @After public void leave() {
        if (activity == null) return;
        openTab(R.id.menu_nav_calling_list);
    }

    private Fragment current() {
        return activity.getSupportFragmentManager().findFragmentById(R.id.fragmentContainerView)
                .getChildFragmentManager().getPrimaryNavigationFragment();
    }

    private int destination() {
        return ((NavHostFragment) activity.getSupportFragmentManager()
                .findFragmentById(R.id.fragmentContainerView)).getNavController().getCurrentDestination().getId();
    }

    private void openTab(int id) {
        await("Tab did not open", () -> {
            if (destination() != id) activity.openTab(id);
            return destination() == id && current() != null && current().isResumed();
        });
    }

    private GridTrackerFragment openMap() {
        openTab(R.id.menu_nav_map);
        await("Map was not laid out", () -> map().binding.azimuthalMap.visibleKm() != null);
        return map();
    }

    private GridTrackerFragment map() { return (GridTrackerFragment) current(); }

    private radio.yl3ask.ft8yl.ui.LiquidTabBar bar() { return activity.findViewById(R.id.nav_view); }

    @Test public void theTabSitsBetweenSpectrumAndLogs() {
        List<Integer> ids = new ArrayList<>();
        runner.runOnMainSync(() -> {
            Menu menu = new PopupMenu(activity, new View(activity)).getMenu();
            activity.getMenuInflater().inflate(R.menu.bottom_nav_menu, menu);
            for (int i = 0; i < menu.size(); i++) ids.add(menu.getItem(i).getItemId());
        });
        assertEquals(Arrays.asList(R.id.menu_nav_calling_list, R.id.menu_nav_spectrum, R.id.menu_nav_map,
                R.id.menu_nav_history, R.id.menu_nav_config), ids);
    }

    @Test public void theTabKeepsTheBarAndGoesBackToDecode() {
        openMap();
        runner.runOnMainSync(() -> assertTrue(activity.findViewById(R.id.nav_view).isShown()));
        runner.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        await("Back did not lead to Decode", () -> destination() == R.id.menu_nav_calling_list);
    }

    @Test public void savedMapStateIsRead() {
        // The old map activity's file: another name would lose the user's settings on upgrade.
        SharedPreferences prefs = runner.getTargetContext()
                .getSharedPreferences("grid_tracker.GridTrackerMainActivity", Context.MODE_PRIVATE);
        boolean before = prefs.getBoolean("cqDots", true);
        try {
            for (boolean dots : new boolean[]{false, true}) {
                prefs.edit().putBoolean("cqDots", dots).commit();
                openMap();
                runner.runOnMainSync(() -> assertEquals(dots, map().binding.cqDots.isChecked()));
                openTab(R.id.menu_nav_calling_list);
            }
        } finally {
            prefs.edit().putBoolean("cqDots", before).commit();
        }
    }

    @Test public void switchingAwayAndBackKeepsTheViewport() throws Exception {
        openMap();
        float[][] seen = new float[2][];
        runner.runOnMainSync(() -> map().binding.azimuthalMap.showPoint(35, 139, 5));
        SystemClock.sleep(300);
        runner.runOnMainSync(() -> seen[0] = map().binding.azimuthalMap.visibleKm());
        java.lang.reflect.Field listener = activity.radioModel().spotFeed.getClass().getDeclaredField("listener");
        listener.setAccessible(true);
        for (int i = 0; i < 10; i++) {
            openTab(R.id.menu_nav_calling_list);
            runner.runOnMainSync(() -> {
                try { assertNull("the closed map still takes spots", listener.get(activity.radioModel().spotFeed)); }
                catch (IllegalAccessException e) { throw new AssertionError(e); }
            });
            openMap();
        }
        SystemClock.sleep(300);
        runner.runOnMainSync(() -> {
            seen[1] = map().binding.azimuthalMap.visibleKm();
            map().binding.azimuthalMap.recenter();
        });
        for (int i = 0; i < 4; i++) assertEquals("viewport " + i, seen[0][i], seen[1][i], 1f);
    }

    @Test public void leavingBeforeTheMapIsLaidOutIsSafe() {
        for (int i = 0; i < 5; i++) {
            runner.runOnMainSync(() -> {
                activity.openTab(R.id.menu_nav_map);
                activity.getSupportFragmentManager().findFragmentById(R.id.fragmentContainerView)
                        .getChildFragmentManager().executePendingTransactions();
                activity.openTab(R.id.menu_nav_calling_list);
                activity.getSupportFragmentManager().findFragmentById(R.id.fragmentContainerView)
                        .getChildFragmentManager().executePendingTransactions();
            });
            SystemClock.sleep(200); // what the closed map posted runs now
        }
        openMap();
    }

    @Test public void openingSettingsLeavesTheMapDark() {
        openMap();
        runner.runOnMainSync(() -> map().openSettings());
        SystemClock.sleep(300);
        runner.runOnMainSync(() -> assertEquals(android.content.res.Configuration.UI_MODE_NIGHT_YES,
                map().binding.getRoot().getContext().getResources().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK));
        openTab(R.id.menu_nav_calling_list); // closes the panel with the map
    }

    @Test public void theNoticeSitsBesideTheRestingBar() {
        runner.runOnMainSync(() -> activity.setRequestedOrientation(
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
        SystemClock.sleep(1500);
        awaitActivity(null);
        try {
            openMap();
            SystemClock.sleep(300);
            runner.runOnMainSync(() -> {
                map().binding.azimuthalMap.setLegend(1, "Spots");
                assertEquals(android.content.res.Configuration.ORIENTATION_LANDSCAPE,
                        activity.getResources().getConfiguration().orientation);
            });
            SystemClock.sleep(300);
            runner.runOnMainSync(() -> {
                View notice = map().binding.mapNotice;
                float dp = notice.getResources().getDisplayMetrics().density;
                assertTrue("too wide", notice.getWidth() <= 320 * dp);
                assertTrue("not on the left", notice.getLeft() <= 9 * dp);
                assertTrue("under the bar", notice.getRight() <= bar().restingSpan().getFirst());
                radio.yl3ask.ft8yl.AppContext.layout().setTabDrop(0f);
            });
            // The bar reads its saved place when it is attached.
            MainActivity before = activity;
            runner.runOnMainSync(before::recreate);
            awaitActivity(before);
            await("Map was not laid out", () -> map().binding.azimuthalMap.visibleKm() != null);
            runner.runOnMainSync(() -> map().binding.azimuthalMap.setLegend(1, "Spots"));
            SystemClock.sleep(500);
            runner.runOnMainSync(() -> assertTrue("under the bar on the left",
                    map().binding.mapNotice.getLeft() >= bar().restingSpan().getSecond()));
        } finally {
            radio.yl3ask.ft8yl.AppContext.layout().setTabDrop(0.5f);
            MainActivity landscape = activity;
            runner.runOnMainSync(() -> landscape.setRequestedOrientation(
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED));
            SystemClock.sleep(1500);
            awaitActivity(null);
        }
    }

    // ---- contacts from QSO Logs ----

    private static final String LOGGED = "ZZ9TEST"; // no such prefix: only this test's rows match

    private void logTwoContacts() {
        android.database.sqlite.SQLiteDatabase db = activity.radioModel().databaseOpr.getDb();
        for (String grid : new String[]{"JO62", "IO91"}) db.execSQL(
                "INSERT INTO QSLTable(call, gridsquare, my_gridsquare, isQSL, qso_date, time_on) VALUES(?,?,?,1,?,?)",
                new Object[]{LOGGED + grid, grid, "KO26", "20261226", "000000"});
    }

    private void showLogs(String key, int filter) {
        runner.runOnMainSync(() -> activity.radioModel().mapFocus.showLogs(key, filter));
    }

    private int records() { return map().trackerMap.recordPaths.size(); }

    @After public void backToLive() {
        if (activity == null) return;
        runner.runOnMainSync(() -> activity.radioModel().mapFocus.showLive());
        activity.radioModel().databaseOpr.getDb()
                .execSQL("DELETE FROM QSLTable WHERE call LIKE ?", new Object[]{LOGGED + "%"});
    }

    @Test public void logsShowABannerAndCloseReturnsToLive() {
        logTwoContacts();
        openMap();
        runner.runOnMainSync(() -> assertEquals(View.GONE, map().binding.mapBanner.getVisibility()));
        showLogs(LOGGED, 1);
        await("Contacts were not drawn", () -> records() == 2);
        runner.runOnMainSync(() -> {
            assertTrue(map().binding.mapBanner.isShown());
            assertEquals("Logs: \"" + LOGGED + "\", confirmed only", map().binding.mapBannerText.getText().toString());
            map().binding.mapBannerClose.performClick();
        });
        await("The live map did not return", () -> records() == 0);
        runner.runOnMainSync(() -> {
            assertEquals(View.GONE, map().binding.mapBanner.getVisibility());
            assertSame(radio.yl3ask.ft8yl.MapView.Live.INSTANCE, activity.radioModel().mapFocus.getState().getValue());
        });
    }

    @SuppressWarnings("unchecked")
    @Test public void decodesWaitWhileLogsAreShown() throws Exception {
        java.lang.reflect.Field field = radio.yl3ask.ft8yl.MainViewModel.class.getDeclaredField("mapDecodes");
        field.setAccessible(true);
        androidx.lifecycle.MutableLiveData<ArrayList<radio.yl3ask.ft8yl.Ft8Message>> decodes =
                (androidx.lifecycle.MutableLiveData<ArrayList<radio.yl3ask.ft8yl.Ft8Message>>)
                        field.get(activity.radioModel());
        radio.yl3ask.ft8yl.Ft8Message heard = new radio.yl3ask.ft8yl.Ft8Message("CQ", "YL3XYZ", "KO26");
        radio.yl3ask.ft8yl.RadioState state = radio.yl3ask.ft8yl.RadioState.current();
        heard.band = state.band;
        heard.signalFormat = state.isFT4 ? radio.yl3ask.ft8yl.FT8Common.FT4_MODE : radio.yl3ask.ft8yl.FT8Common.FT8_MODE;
        heard.utcTime = radio.yl3ask.ft8yl.timer.UtcTimer.getSystemTime();
        heard.utcTime -= heard.utcTime % 15000;
        openMap();
        showLogs(LOGGED, 0);
        await("No banner", () -> map().binding.mapBanner.isShown());
        runner.runOnMainSync(() -> {
            decodes.setValue(new ArrayList<>(Arrays.asList(heard)));
            assertEquals("a decode was drawn over the log view", 0, map().trackerMap.stations.size());
            activity.radioModel().mapFocus.showLive();
        });
        await("The latest slot was not drawn", () -> map().trackerMap.stations.size() == 1);
        runner.runOnMainSync(() -> decodes.setValue(new ArrayList<>()));
    }

    @Test public void lateResultsDoNotDrawOnTheLiveMap() {
        logTwoContacts();
        openMap();
        showLogs(LOGGED, 0);
        await("The query did not start", () -> map().binding.mapBanner.isShown());
        runner.runOnMainSync(() -> activity.radioModel().mapFocus.showLive());
        SystemClock.sleep(2000);
        runner.runOnMainSync(() -> assertEquals(0, records()));
    }

    @Test public void rotationKeepsTheContactsOnce() {
        logTwoContacts();
        openMap();
        showLogs(LOGGED, 0);
        await("Contacts were not drawn", () -> records() == 2);
        MainActivity before = activity;
        runner.runOnMainSync(before::recreate);
        awaitActivity(before);
        await("Contacts did not come back", () -> current() instanceof GridTrackerFragment && records() == 2);
        // Coming back from the home screen starts the map again without drawing them twice.
        runner.runOnMainSync(() -> activity.moveTaskToBack(true));
        await("Still in front", () -> !activity.getLifecycle().getCurrentState()
                .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED));
        Context context = runner.getTargetContext();
        context.startActivity(new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        awaitActivity(null);
        SystemClock.sleep(1000);
        runner.runOnMainSync(() -> {
            assertTrue(map().binding.mapBanner.isShown());
            assertEquals(2, records());
        });
    }

    // ---- the message list's long-press menu ----

    private static radio.yl3ask.ft8yl.Ft8Message heard(String from) {
        radio.yl3ask.ft8yl.Ft8Message message = new radio.yl3ask.ft8yl.Ft8Message(1, 0, "CQ", from, "KO26");
        message.band = radio.yl3ask.ft8yl.RadioState.current().band;
        message.utcTime = radio.yl3ask.ft8yl.timer.UtcTimer.getSystemTime();
        message.utcTime -= message.utcTime % 15000; // as decoded: just before a slot, it would count as the next one's
        return message;
    }

    private android.widget.TextView menuItem(View view, String text) {
        if (view instanceof android.widget.TextView
                && ((android.widget.TextView) view).getText().toString().contains(text))
            return (android.widget.TextView) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            android.widget.TextView found = menuItem(((ViewGroup) view).getChildAt(i), text);
            if (found != null) return found;
        }
        return null;
    }

    /** Long-presses the first row of Decode's or the map's list, then lets a decode batch put another station there. */
    private void longPressThenRebind(boolean onMap) {
        if (onMap) openMap();
        androidx.recyclerview.widget.RecyclerView[] list = new androidx.recyclerview.widget.RecyclerView[1];
        runner.runOnMainSync(() -> {
            if (onMap) map().messages.open();
            list[0] = onMap ? map().binding.callMessagesRecyclerView
                    : activity.findViewById(R.id.calling_list_recyclerView);
            ((radio.yl3ask.ft8yl.ui.CallingListAdapter) list[0].getAdapter())
                    .refresh(new ArrayList<>(Arrays.asList(heard("YL3XYZ"))));
        });
        await("No row", () -> list[0].isShown() && list[0].getChildCount() == 1);
        SystemClock.sleep(500); // the pane slides in
        long down = SystemClock.uptimeMillis();
        for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_CANCEL}) {
            runner.runOnMainSync(() -> {
                android.view.MotionEvent event = android.view.MotionEvent.obtain(
                        down, SystemClock.uptimeMillis(), action, 20, 10, 0);
                list[0].getChildAt(0).findViewById(R.id.callListCardView).dispatchTouchEvent(event);
                event.recycle();
            });
            SystemClock.sleep(800); // the hold
        }
        runner.runOnMainSync(() -> ((radio.yl3ask.ft8yl.ui.CallingListAdapter) list[0].getAdapter())
                .refresh(new ArrayList<>(Arrays.asList(heard("DL1ABC"), heard("YL3XYZ")))));
        SystemClock.sleep(500);
    }

    private void tapMenu(String text) {
        runner.runOnMainSync(() -> {
            android.widget.TextView item = null;
            for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews())
                if (item == null && window != activity.getWindow().getDecorView()) item = menuItem(window, text);
            assertNotNull("no menu item " + text, item);
            item.performClick();
        });
    }

    @Test public void theMenuCallsTheStationItWasOpenedOn() { callFromMenu(true); }

    @Test public void theDecodeMenuCallsTheStationItWasOpenedOn() { callFromMenu(false); }

    private void callFromMenu(boolean onMap) {
        longPressThenRebind(onMap);
        try {
            tapMenu("Call YL3XYZ");
            SystemClock.sleep(300);
            runner.runOnMainSync(() -> assertEquals("YL3XYZ",
                    activity.radioModel().ft8TransmitSignal.mutableToCallsign.getValue().callsign));
        } finally {
            runner.runOnMainSync(() -> {
                activity.radioModel().calls.stop();
                if (onMap) map().messages.close();
            });
        }
    }

    @Test public void theMenuOpensTheLogForTheStation() {
        longPressThenRebind(true);
        runner.runOnMainSync(() -> map().messages.close());
        tapMenu(String.format(activity.getString(R.string.qsl_query_log_menu), "YL3XYZ"));
        await("The log did not open", () -> destination() == R.id.menu_nav_history);
        runner.runOnMainSync(() -> {
            radio.yl3ask.ft8yl.ui.LogViewModel logs = new androidx.lifecycle.ViewModelProvider(activity)
                    .get(radio.yl3ask.ft8yl.ui.LogViewModel.class);
            assertEquals("YL3XYZ", logs.getCurrent().key);
            logs.search("");
        });
    }

    @Test public void theGearUnderRecenterOpensTheMapSettings() {
        openMap();
        runner.runOnMainSync(() -> {
            View gear = map().binding.mapSettingsButton, recenter = map().binding.mapRecenterButton;
            assertTrue(gear.isShown() && gear.getTop() >= recenter.getBottom());
            assertEquals(recenter.getLeft(), gear.getLeft());
            gear.performClick();
        });
        await("The map settings did not open", () -> android.view.inspector.WindowInspector.getGlobalWindowViews()
                .stream().anyMatch(window -> window.findViewById(R.id.dayNight) != null));
        runner.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
    }

    @SuppressWarnings("unchecked")
    @Test public void settingsLeadToAConnectedFlexRadio() throws Exception {
        java.lang.reflect.Field field =
                radio.yl3ask.ft8yl.MainViewModel.class.getDeclaredField("mutableIsFlexRadioWriter");
        field.setAccessible(true);
        androidx.lifecycle.MutableLiveData<Boolean> flex =
                (androidx.lifecycle.MutableLiveData<Boolean>) field.get(activity.radioModel());
        openTab(R.id.menu_nav_config);
        try {
            runner.runOnMainSync(() -> {
                View button = activity.findViewById(R.id.flexRadioButton);
                assertEquals(View.GONE, button.getVisibility());
                flex.setValue(true);
                assertEquals(View.VISIBLE, button.getVisibility());
                button.performClick();
                assertEquals(R.id.flexRadioInfoFragment, destination());
                // Back before the screen is built: without a radio it has nothing to show.
                ((NavHostFragment) activity.getSupportFragmentManager()
                        .findFragmentById(R.id.fragmentContainerView)).getNavController().popBackStack();
            });
        } finally {
            runner.runOnMainSync(() -> flex.setValue(false));
        }
    }

    // ---- memory ----

    private void awaitFreed(String what, java.lang.ref.WeakReference<?> reference) {
        for (int i = 0; i < 30; i++) {
            Runtime.getRuntime().gc();
            SystemClock.sleep(100);
            if (reference.get() == null) return;
        }
        fail(what + " is still in memory");
    }

    @SuppressWarnings("unchecked")
    @Test public void aClosedMapIsFreed() throws Exception {
        java.lang.reflect.Field field = radio.yl3ask.ft8yl.MainViewModel.class.getDeclaredField("mapDecodes");
        field.setAccessible(true);
        androidx.lifecycle.MutableLiveData<ArrayList<radio.yl3ask.ft8yl.Ft8Message>> decodes =
                (androidx.lifecycle.MutableLiveData<ArrayList<radio.yl3ask.ft8yl.Ft8Message>>)
                        field.get(activity.radioModel());
        openMap();
        java.lang.ref.WeakReference<?>[] closed = new java.lang.ref.WeakReference<?>[1];
        runner.runOnMainSync(() -> {
            decodes.setValue(new ArrayList<>(Arrays.asList(heard("YL3XYZ")))); // shown until its slot expires
            assertEquals(1, map().trackerMap.stations.size());
            closed[0] = new java.lang.ref.WeakReference<>(map());
        });
        openTab(R.id.menu_nav_calling_list);
        awaitFreed("the closed map", closed[0]);
        runner.runOnMainSync(() -> decodes.setValue(new ArrayList<>()));
    }

    @Test public void theDecodeViewIsFreedUnderAnotherTab() {
        java.lang.ref.WeakReference<?>[] closed = new java.lang.ref.WeakReference<?>[1];
        runner.runOnMainSync(() -> closed[0] = new java.lang.ref.WeakReference<>(current().getView()));
        openTab(R.id.menu_nav_history);
        awaitFreed("the Decode view", closed[0]);
    }

    // ---- swipes ----

    /** Drags a list's first row sideways, far enough to act only if {@code finish}; returns the colour uncovered. */
    private int swipeFirstRow(androidx.recyclerview.widget.RecyclerView list, boolean right, boolean finish) {
        int[] colour = new int[1];
        float[] at = new float[2];
        long down = SystemClock.uptimeMillis();
        runner.runOnMainSync(() -> {
            View row = list.getChildAt(0);
            at[0] = list.getWidth() * (right ? .1f : .9f);
            at[1] = row.getBottom() - 8;
        });
        int steps = 12;
        for (int i = 0; i <= steps + 1; i++) {
            int step = i;
            runner.runOnMainSync(() -> {
                int action = step == 0 ? android.view.MotionEvent.ACTION_DOWN : step <= steps
                        ? android.view.MotionEvent.ACTION_MOVE : finish
                        ? android.view.MotionEvent.ACTION_UP : android.view.MotionEvent.ACTION_CANCEL;
                float dx = list.getWidth() * (finish ? .75f : .4f) * Math.min(step, steps) / steps * (right ? 1 : -1);
                android.view.MotionEvent event = android.view.MotionEvent.obtain(
                        down, SystemClock.uptimeMillis(), action, at[0] + dx, at[1], 0);
                list.dispatchTouchEvent(event);
                event.recycle();
                if (step == steps / 2) {
                    android.graphics.Bitmap shot = android.graphics.Bitmap.createBitmap(
                            list.getWidth(), list.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
                    list.draw(new android.graphics.Canvas(shot));
                    colour[0] = shot.getPixel(right ? 3 : list.getWidth() - 4, (int) at[1]);
                }
            });
            SystemClock.sleep(30);
        }
        SystemClock.sleep(600); // the row settles
        return colour[0];
    }

    private static String hex(int colour) { return Integer.toHexString(colour); }

    private static int colour(Context context, int id) {
        return androidx.core.content.ContextCompat.getColor(context, id);
    }

    @Test public void mapSwipesLookAndActLikeDecode() {
        openMap();
        androidx.recyclerview.widget.RecyclerView[] list = new androidx.recyclerview.widget.RecyclerView[1];
        runner.runOnMainSync(() -> {
            map().messages.open();
            map().callingListAdapter.refresh(new ArrayList<>(Arrays.asList(heard("YL3XYZ"))));
        });
        try {
            await("No row", () -> {
                list[0] = map().binding.callMessagesRecyclerView;
                return list[0].isShown() && list[0].getChildCount() == 1;
            });
            SystemClock.sleep(500); // the pane slides in
            Context dark = list[0].getContext();
            assertEquals(hex(colour(dark, R.color.ui_accent)), hex(swipeFirstRow(list[0], false, false)));
            assertEquals(hex(colour(dark, R.color.ui_selected_surface)), hex(swipeFirstRow(list[0], true, true)));
            assertTrue("the station was not hidden",
                    radio.yl3ask.ft8yl.GeneralVariables.isHiddenCallsign("YL3XYZ", 1));
        } finally {
            runner.runOnMainSync(() -> {
                activity.radioModel().calls.stop();
                radio.yl3ask.ft8yl.GeneralVariables.clearHiddenCallsigns();
                map().messages.close();
            });
        }
    }

    private static radio.yl3ask.ft8yl.log.QSLRecordStr logged(int id, String call) {
        radio.yl3ask.ft8yl.log.QSLRecordStr record = new radio.yl3ask.ft8yl.log.QSLRecordStr();
        record.id = id; // below 0: on screen only
        record.setCall(call);
        return record;
    }

    private static radio.yl3ask.ft8yl.log.LogQSLAdapter show(androidx.recyclerview.widget.RecyclerView list,
            radio.yl3ask.ft8yl.log.QSLRecordStr... records) {
        radio.yl3ask.ft8yl.log.LogQSLAdapter adapter =
                (radio.yl3ask.ft8yl.log.LogQSLAdapter) list.getAdapter();
        adapter.clearRecords();
        adapter.setQSLList(new ArrayList<>(Arrays.asList(records)));
        return adapter;
    }

    private androidx.recyclerview.widget.RecyclerView openLog(radio.yl3ask.ft8yl.log.QSLRecordStr... records) {
        openTab(R.id.menu_nav_history);
        SystemClock.sleep(1000); // its own query has answered
        androidx.recyclerview.widget.RecyclerView list = activity.findViewById(R.id.logRecyclerView);
        runner.runOnMainSync(() -> show(list, records));
        await("No log rows", () -> list.getChildCount() == records.length);
        return list;
    }

    @Test public void logSwipesUseTheThemeColours() {
        androidx.recyclerview.widget.RecyclerView list = openLog(logged(-1, "YL3XYZ"));
        assertEquals(hex(colour(activity, R.color.ui_accent)), hex(swipeFirstRow(list, false, false)));
        assertEquals(hex(colour(activity, R.color.m3_error_container)), hex(swipeFirstRow(list, true, false)));
    }

    @Test public void theLogDeletesTheContactThatWasSwiped() {
        androidx.recyclerview.widget.RecyclerView list = openLog(logged(-1, "YL3XYZ"), logged(-2, "DL1ABC"));
        swipeFirstRow(list, true, true);
        // The log is read again behind the question, with a newer contact on top.
        runner.runOnMainSync(() -> show(list, logged(-3, "OK1NEW"), logged(-1, "YL3XYZ"), logged(-2, "DL1ABC")));
        await("The list did not reload", () -> list.getChildCount() == 3);
        runner.runOnMainSync(() -> {
            View ok = null;
            for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews())
                if (window != activity.getWindow().getDecorView() && window.findViewById(android.R.id.button1) != null)
                    ok = window.findViewById(android.R.id.button1);
            assertNotNull("nothing asked before deleting", ok);
            ok.performClick();
        });
        SystemClock.sleep(500);
        runner.runOnMainSync(() -> {
            radio.yl3ask.ft8yl.log.LogQSLAdapter adapter =
                    (radio.yl3ask.ft8yl.log.LogQSLAdapter) list.getAdapter();
            List<String> left = new ArrayList<>();
            for (int i = 0; i < adapter.getItemCount(); i++) left.add(adapter.getRecord(i).getCall());
            assertEquals(Arrays.asList("OK1NEW", "DL1ABC"), left);
        });
    }

    private static radio.yl3ask.ft8yl.log.QSLRecordStr logged(int id, String call, String time) {
        radio.yl3ask.ft8yl.log.QSLRecordStr record = logged(id, call);
        record.setTime_on(time);
        return record;
    }

    private static String heading(View row) {
        android.widget.TextView day = row.findViewById(R.id.calling_slot_header);
        return day.getVisibility() == View.VISIBLE ? day.getText().toString() : null;
    }

    @Test public void theLogPutsContactsUnderTheirDay() {
        androidx.recyclerview.widget.RecyclerView list = openLog(logged(-1, "YL3XYZ", "20201218-081500"),
                logged(-2, "DL1ABC", "20201218-080000"), logged(-3, "OK1NEW", "20201217-235900"));
        runner.runOnMainSync(() -> {
            assertEquals("18 Dec 2020", heading(list.getChildAt(0)));
            assertNull(heading(list.getChildAt(1)));
            assertEquals("17 Dec 2020", heading(list.getChildAt(2)));
            assertEquals("08:15", ((android.widget.TextView) list.getChildAt(0).findViewById(R.id.logTime)).getText().toString());
            // Without the day's first contact, the next one takes over the heading.
            radio.yl3ask.ft8yl.log.LogQSLAdapter adapter = (radio.yl3ask.ft8yl.log.LogQSLAdapter) list.getAdapter();
            adapter.delete(adapter.getRecord(0));
        });
        await("The heading went with the deleted contact",
                () -> list.getChildCount() == 2 && "18 Dec 2020".equals(heading(list.getChildAt(0))));
    }

    @Test public void theLogSearchTakesTheSummarysPlaceUntilClosed() {
        openTab(R.id.menu_nav_history);
        radio.yl3ask.ft8yl.ui.LogViewModel[] logs = new radio.yl3ask.ft8yl.ui.LogViewModel[1];
        runner.runOnMainSync(() -> {
            logs[0] = new androidx.lifecycle.ViewModelProvider(activity).get(radio.yl3ask.ft8yl.ui.LogViewModel.class);
            android.widget.EditText field = activity.findViewById(R.id.logSearchEdit);
            View summary = activity.findViewById(R.id.logSummary), button = activity.findViewById(R.id.logSearchButton);
            assertFalse(field.isShown());
            button.performClick();
            assertTrue(field.isShown());
            assertFalse(summary.isShown());
            field.setText("YL3");
            assertEquals("YL3", logs[0].getCurrent().key);
        });
        openTab(R.id.menu_nav_calling_list);
        openTab(R.id.menu_nav_history);
        runner.runOnMainSync(() -> {
            android.widget.EditText field = activity.findViewById(R.id.logSearchEdit);
            assertTrue("a running search must stay in sight", field.isShown());
            assertEquals("YL3", field.getText().toString());
            activity.findViewById(R.id.logSearchButton).performClick();
            assertEquals("", logs[0].getCurrent().key);
            assertTrue(activity.findViewById(R.id.logSummary).isShown());
        });
    }

    @Test public void theLogHeaderSwitchesBetweenContactsAndCallsigns() {
        openTab(R.id.menu_nav_history);
        runner.runOnMainSync(() -> {
            ViewGroup choices = (ViewGroup) ((ViewGroup) activity.findViewById(R.id.listFilter)).getChildAt(0);
            View reports = activity.findViewById(R.id.logSentHeader), pin = activity.findViewById(R.id.locationInMapImageButton);
            assertTrue(reports.isShown() && pin.isShown());
            choices.getChildAt(1).performClick();
        });
        try {
            await("The callsigns did not show", () -> ((androidx.recyclerview.widget.RecyclerView) activity
                    .findViewById(R.id.logRecyclerView)).getAdapter() instanceof radio.yl3ask.ft8yl.log.LogCallsignAdapter);
            runner.runOnMainSync(() -> {
                assertFalse("callsigns have no reports", activity.findViewById(R.id.logSentHeader).isShown());
                assertFalse(activity.findViewById(R.id.locationInMapImageButton).isShown());
            });
        } finally {
            runner.runOnMainSync(() -> new androidx.lifecycle.ViewModelProvider(activity)
                    .get(radio.yl3ask.ft8yl.ui.LogViewModel.class).setShowCallsigns(false));
        }
    }

    @Test public void theLogLoadsMoreBeforeItsLoadedRowsRunOut() {
        android.database.sqlite.SQLiteDatabase db = activity.radioModel().databaseOpr.getDb();
        int size = 1000;
        db.beginTransaction();
        try {
            for (int i = 0; i < size; i++)
                db.execSQL("insert into QSLTable(call,band,mode,qso_date,time_on,qso_date_off,time_off,isQSL,isLotW_QSL)"
                        + " values(?,'40M','FT8','20201218','081500','20201218','081500',0,0)", new Object[]{"ZZ9T" + i});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        radio.yl3ask.ft8yl.ui.LogViewModel logs = new androidx.lifecycle.ViewModelProvider(activity)
                .get(radio.yl3ask.ft8yl.ui.LogViewModel.class);
        try {
            runner.runOnMainSync(() -> logs.search("ZZ9T"));
            openTab(R.id.menu_nav_history);
            for (boolean callsigns : new boolean[]{false, true}) {
                runner.runOnMainSync(() -> logs.setShowCallsigns(callsigns));
                androidx.recyclerview.widget.RecyclerView list = activity.findViewById(R.id.logRecyclerView);
                await("No first page", () -> list.getChildCount() > 0
                        && list.getAdapter() instanceof radio.yl3ask.ft8yl.log.LogCallsignAdapter == callsigns);
                int[] loaded = new int[1];
                while (loaded[0] < size) {
                    runner.runOnMainSync(() -> {
                        loaded[0] = list.getAdapter().getItemCount();
                        list.scrollToPosition(loaded[0] - 40); // the end stays out of sight
                    });
                    if (loaded[0] < size) await("Nothing more after " + loaded[0] + " rows, callsigns " + callsigns,
                            () -> list.getAdapter().getItemCount() > loaded[0]);
                }
                assertEquals(size, loaded[0]);
            }
        } finally {
            db.execSQL("delete from QSLTable where call like 'ZZ9T%'");
            runner.runOnMainSync(() -> {
                logs.setShowCallsigns(false);
                logs.search("");
            });
        }
    }

    // ---- the decoded list's end ----

    private void hear(int count) {
        List<radio.yl3ask.ft8yl.Ft8Message> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) rows.add(heard("YL3XYZ"));
        hear(rows);
    }

    private void hear(List<radio.yl3ask.ft8yl.Ft8Message> rows) {
        try {
            java.lang.reflect.Field field = radio.yl3ask.ft8yl.MainViewModel.class.getDeclaredField("decodes");
            field.setAccessible(true);
            radio.yl3ask.ft8yl.MessageHistory decodes =
                    (radio.yl3ask.ft8yl.MessageHistory) field.get(activity.radioModel());
            java.lang.reflect.Method publish =
                    radio.yl3ask.ft8yl.MainViewModel.class.getDeclaredMethod("publishDecodes");
            publish.setAccessible(true);
            runner.runOnMainSync(() -> {
                synchronized (decodes) { decodes.addAll(rows); }
                try { publish.invoke(activity.radioModel()); }
                catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        SystemClock.sleep(300);
    }

    private boolean atEnd() {
        boolean[] end = new boolean[1];
        runner.runOnMainSync(() -> {
            androidx.recyclerview.widget.RecyclerView list = activity.findViewById(R.id.calling_list_recyclerView);
            end[0] = list.getChildCount() > 0 && !list.canScrollVertically(1);
        });
        return end[0];
    }

    @Test public void theDecodedListOpensAndStaysAtItsEnd() {
        radio.yl3ask.ft8yl.settings.LayoutState layout = radio.yl3ask.ft8yl.AppContext.layout();
        radio.yl3ask.ft8yl.settings.PaneLayout before = layout.pane("waterfall.portrait");
        runner.runOnMainSync(() -> {
            layout.setOpen("waterfall.portrait", true);
            layout.setFraction("waterfall.portrait", 0.6f);
        });
        try {
            openTab(R.id.menu_nav_history);
            hear(60);
            openTab(R.id.menu_nav_calling_list);
            SystemClock.sleep(500);
            assertTrue("opened above the end", atEnd());
            hear(30);
            assertTrue("did not follow new rows", atEnd());
        } finally {
            runner.runOnMainSync(() -> {
                layout.setFraction("waterfall.portrait", before == null ? 0f : before.fraction);
                if (before != null) layout.setOpen("waterfall.portrait", before.open);
                activity.radioModel().clearFt8MessageList();
            });
        }
    }

    @Test public void theMapListsTheMessagesChosenOnDecode() {
        radio.yl3ask.ft8yl.settings.LayoutState layout = radio.yl3ask.ft8yl.AppContext.layout();
        boolean before = layout.getCallableOnly();
        try {
            hear(1); // a CQ
            radio.yl3ask.ft8yl.Ft8Message busy = heard("YL3XYZ");
            busy.callsignTo = "YL3ABC";
            busy.extraInfo = "-10";
            hear(java.util.Collections.singletonList(busy));
            for (boolean callable : new boolean[]{true, false}) {
                runner.runOnMainSync(() -> layout.setCallableOnly(callable));
                openMap();
                runner.runOnMainSync(() -> assertEquals("callable only " + callable, callable ? 1 : 2,
                        map().callingListAdapter.getItemCount()));
                openTab(R.id.menu_nav_calling_list);
            }
        } finally {
            runner.runOnMainSync(() -> {
                layout.setCallableOnly(before);
                activity.radioModel().clearFt8MessageList();
            });
        }
    }

    @Test public void anArrowLeadsBackToTheEndOfTheDecodedList() {
        try {
            hear(90);
            androidx.recyclerview.widget.RecyclerView list = activity.findViewById(R.id.calling_list_recyclerView);
            View arrow = activity.findViewById(R.id.listEndButton);
            assertNotNull("no arrow", arrow);
            runner.runOnMainSync(() -> assertFalse("shown at the end", arrow.isShown()));
            runner.runOnMainSync(() -> list.scrollBy(0, -list.getHeight() * 3));
            int[] first = new int[1];
            runner.runOnMainSync(() -> {
                assertTrue("not shown far up", arrow.isShown());
                first[0] = list.getChildAdapterPosition(list.getChildAt(0));
            });
            hear(30);
            runner.runOnMainSync(() -> assertEquals("new rows moved the list", first[0],
                    list.getChildAdapterPosition(list.getChildAt(0))));
            runner.runOnMainSync(arrow::performClick);
            SystemClock.sleep(300);
            assertTrue("not at the end", atEnd());
            runner.runOnMainSync(() -> assertFalse("still shown", arrow.isShown()));
        } finally {
            runner.runOnMainSync(() -> activity.radioModel().clearFt8MessageList());
        }
    }

    // ---- the screen rebuilt ----

    private void recreate() {
        MainActivity old = activity;
        runner.runOnMainSync(old::recreate);
        awaitActivity(old);
    }

    private void rotate(int orientation) {
        MainActivity old = activity;
        runner.runOnMainSync(() -> old.setRequestedOrientation(orientation));
        awaitActivity(old);
        SystemClock.sleep(500);
    }

    @Test public void screensEndAtTheBarInPortraitAndUnderItInLandscape() {
        runner.runOnMainSync(() -> assertEquals(bar().getTop(),
                activity.findViewById(R.id.fragmentContainerView).getBottom()));
        rotate(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        try {
            runner.runOnMainSync(() -> {
                View screens = activity.findViewById(R.id.fragmentContainerView);
                View window = (View) screens.getParent();
                assertEquals(window.getHeight() - window.getPaddingBottom(), screens.getBottom());
                assertEquals(window.getWidth() - window.getPaddingLeft() - window.getPaddingRight(), screens.getWidth());
            });
        } finally {
            rotate(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
    }

    @Test public void sideInsetsAreTakenOnce() {
        androidx.core.view.WindowInsetsCompat insets = new androidx.core.view.WindowInsetsCompat.Builder()
                .setInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout(),
                        androidx.core.graphics.Insets.of(40, 0, 0, 0))
                .setInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars(),
                        androidx.core.graphics.Insets.of(0, 0, 48, 24))
                .build();
        View window = activity.findViewById(R.id.container);
        View screens = activity.findViewById(R.id.fragmentContainerView);
        View shelf = activity.findViewById(R.id.vfoShelf);
        runner.runOnMainSync(() -> {
            androidx.core.view.ViewCompat.dispatchApplyWindowInsets(window, insets);
            try {
                for (View inside : new View[]{bar(), screens, shelf}) {
                    assertEquals("left of " + inside, 40, window.getPaddingLeft() + inside.getPaddingLeft());
                    assertEquals("right of " + inside, 48, window.getPaddingRight() + inside.getPaddingRight());
                }
                assertEquals(0, window.getPaddingBottom());
                assertEquals(24, bar().getPaddingBottom());
            } finally {
                window.requestApplyInsets();
            }
        });
    }

    @Test public void aCollapsedWaterfallIsReadyToOpen() throws Exception {
        java.lang.reflect.Field source = radio.yl3ask.ft8yl.ui.WaterfallView.class.getDeclaredField("spectrum");
        source.setAccessible(true);
        radio.yl3ask.ft8yl.settings.LayoutState layout = radio.yl3ask.ft8yl.AppContext.layout();
        runner.runOnMainSync(() -> layout.setOpen("waterfall.portrait", false));
        try {
            recreate();
            SystemClock.sleep(1000);
            runner.runOnMainSync(() -> {
                assertFalse(activity.findViewById(R.id.spectrumView).isShown());
                try {
                    assertNotNull("still waiting for a size",
                            source.get(activity.findViewById(R.id.controlWaterfallView)));
                } catch (IllegalAccessException e) { throw new AssertionError(e); }
            });
        } finally {
            runner.runOnMainSync(() -> layout.setOpen("waterfall.portrait", true));
            recreate();
        }
    }

    @SuppressWarnings("unchecked")
    @Test public void rotationWithACableRadioConnectedDoesNotAskForThePort() throws Exception {
        java.lang.reflect.Field field =
                radio.yl3ask.ft8yl.MainViewModel.class.getDeclaredField("mutableSerialPortsWriter");
        field.setAccessible(true);
        radio.yl3ask.ft8yl.MainViewModel model = activity.radioModel();
        androidx.lifecycle.MutableLiveData<ArrayList<radio.yl3ask.ft8yl.connector.CableSerialPort.SerialPort>> ports =
                (androidx.lifecycle.MutableLiveData<ArrayList<radio.yl3ask.ft8yl.connector.CableSerialPort.SerialPort>>)
                        field.get(model);
        radio.yl3ask.ft8yl.settings.SettingsRepository settings = radio.yl3ask.ft8yl.AppContext.settings();
        int control = radio.yl3ask.ft8yl.AppContext.preferences().controlMode;
        int connect = radio.yl3ask.ft8yl.AppContext.preferences().connectMode;
        radio.yl3ask.ft8yl.rigs.BaseRig before = model.baseRig;
        java.util.function.Supplier<View> picker = () -> activity.findViewById(R.id.selectSerialPortLayout);
        try {
            runner.runOnMainSync(() -> {
                settings.setControlMode(radio.yl3ask.ft8yl.database.ControlMode.CAT);
                settings.setConnectMode(radio.yl3ask.ft8yl.connector.ConnectMode.USB_CABLE);
                ports.setValue(new ArrayList<>(Arrays.asList(
                        new radio.yl3ask.ft8yl.connector.CableSerialPort.SerialPort(1, 2, 3, 0, null))));
                assertTrue("no port to choose from", picker.get().isShown());
                model.baseRig = new ConnectedRig();
            });
            recreate();
            SystemClock.sleep(500);
            runner.runOnMainSync(() -> {
                assertFalse("asked again", picker.get().isShown());
                // Asked for in Settings, it still comes up.
                ports.setValue(new ArrayList<>(ports.getValue()));
                assertTrue(picker.get().isShown());
            });
        } finally {
            runner.runOnMainSync(() -> {
                model.baseRig = before;
                ports.setValue(new ArrayList<>());
                settings.setControlMode(control);
                settings.setConnectMode(connect);
            });
        }
    }

    private static class ConnectedRig extends radio.yl3ask.ft8yl.rigs.BaseRig {
        @Override public boolean isConnected() { return true; }
        @Override public void onReceiveData(byte[] data) {}
        @Override public void readFreqFromRig() {}
        @Override public String getName() { return "Test"; }
    }
}
