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
import radio.yl3ask.ft8yl.floatview.FloatView;

/** The map as a tab of the main screen. Emulator only: it opens the app with its saved settings. */
public class MapTabTest {
    private final Instrumentation runner = InstrumentationRegistry.getInstrumentation();
    private MainActivity activity;

    private void await(String description, BooleanSupplier condition) {
        boolean[] ready = new boolean[1];
        for (int i = 0; i < 100; i++) {
            runner.runOnMainSync(() -> ready[0] = condition.getAsBoolean());
            if (ready[0]) return;
            SystemClock.sleep(100);
        }
        fail(description);
    }

    private void awaitActivity(MainActivity previous) {
        await("MainActivity did not resume", () -> {
            for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED))
                if (a instanceof MainActivity && a != previous) {
                    activity = (MainActivity) a;
                    return true;
                }
            return false;
        });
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
        runner.runOnMainSync(() -> activity.openTab(id));
        await("Tab did not open", () -> destination() == id && current() != null && current().isResumed());
    }

    private GridTrackerFragment openMap() {
        openTab(R.id.menu_nav_map);
        await("Map was not laid out", () -> map().binding.azimuthalMap.visibleKm() != null);
        return map();
    }

    private GridTrackerFragment map() { return (GridTrackerFragment) current(); }

    private radio.yl3ask.ft8yl.ui.LiquidTabBar bar() { return activity.findViewById(R.id.nav_view); }

    private FloatView floating(View view) {
        if (view instanceof FloatView) return (FloatView) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            FloatView found = floating(((ViewGroup) view).getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private boolean hasButton(String name) {
        return floating(activity.getWindow().getDecorView()).getButtonByName(name) != null;
    }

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

    @Test public void settingsButtonShowsOnlyOnTheMap() {
        runner.runOnMainSync(() -> {
            assertFalse(hasButton("grid_tracker_config"));
            assertFalse("the tab replaces the globe button", hasButton("grid_tracker"));
        });
        openMap();
        runner.runOnMainSync(() -> assertTrue(hasButton("grid_tracker_config")));
        openTab(R.id.menu_nav_spectrum);
        runner.runOnMainSync(() -> assertFalse(hasButton("grid_tracker_config")));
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
}
