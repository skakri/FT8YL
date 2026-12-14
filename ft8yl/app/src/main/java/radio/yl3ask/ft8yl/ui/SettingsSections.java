package radio.yl3ask.ft8yl.ui;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import com.google.android.material.tabs.TabLayout;
import radio.yl3ask.ft8yl.databinding.FragmentConfigBinding;

final class SettingsSections {
    private SettingsSections() {}

    static void save(FragmentConfigBinding binding, Bundle state) {
        if (binding == null) return;
        int y = binding.scrollView3.getScrollY();
        ViewGroup form = binding.scrollLinearLayout;
        for (int i = 0; i < form.getChildCount(); i++) {
            View card = form.getChildAt(i);
            if (card.getVisibility() == View.VISIBLE && card.getBottom() > y) {
                state.putInt("settingsCard", card.getId());
                state.putInt("settingsOffset", y - card.getTop());
                break;
            }
        }
    }

    /** Keep one scrollable form so moving between sections never recreates radio controls. */
    static void bind(FragmentConfigBinding binding, Bundle state) {
        TabLayout tabs = binding.settingsTabs;
        android.widget.ScrollView scroll = binding.scrollView3;
        android.widget.TextView[] headings = {binding.sectionStation, binding.sectionRadio,
                binding.sectionLogging, binding.sectionApp};
        for (android.widget.TextView heading : headings) {
            tabs.addTab(tabs.newTab().setText(heading.getText()));
        }
        class Sections implements TabLayout.OnTabSelectedListener, View.OnScrollChangeListener {
            private boolean followingScroll;

            private void jump(TabLayout.Tab tab) {
                if (followingScroll) return;
                scroll.clearFocus();
                scroll.scrollTo(0, headings[tab.getPosition()].getTop());
            }

            @Override public void onTabSelected(TabLayout.Tab tab) { jump(tab); }
            @Override public void onTabReselected(TabLayout.Tab tab) { jump(tab); }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}

            @Override public void onScrollChange(View view, int x, int y, int oldX, int oldY) {
                int section = 0;
                while (section + 1 < headings.length && headings[section + 1].getTop() <= y) section++;
                if (!view.canScrollVertically(1)) section = headings.length - 1;
                if (section == tabs.getSelectedTabPosition()) return;
                followingScroll = true;
                tabs.selectTab(tabs.getTabAt(section));
                followingScroll = false;
            }
        }
        Sections sections = new Sections();
        scroll.setOnScrollChangeListener(sections);
        tabs.addOnTabSelectedListener(sections);
        int anchor = state == null ? View.NO_ID : state.getInt("settingsCard", View.NO_ID);
        int offset = state == null ? 0 : state.getInt("settingsOffset");
        androidx.core.view.OneShotPreDrawListener.add(scroll, () -> {
            View card = anchor == View.NO_ID ? null : scroll.findViewById(anchor);
            if (card != null && card.getVisibility() == View.VISIBLE) {
                scroll.scrollTo(0, card.getTop() + Math.min(offset, card.getHeight() - 1));
            }
            sections.onScrollChange(scroll, 0, scroll.getScrollY(), 0, 0);
            tabs.setScrollPosition(tabs.getSelectedTabPosition(), 0f, true);
        });
    }

    static void detach(FragmentConfigBinding binding) {
        binding.scrollView3.setOnScrollChangeListener(null);
        binding.settingsTabs.clearOnTabSelectedListeners();
    }
}
