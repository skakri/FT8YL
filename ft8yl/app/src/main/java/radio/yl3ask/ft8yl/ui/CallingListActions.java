package radio.yl3ask.ft8yl.ui;

import android.os.Bundle;

import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import radio.yl3ask.ft8yl.MainActivity;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;

/** Actions shared by the fragments that show a {@link CallingListAdapter}. */
final class CallingListActions {
    private CallingListActions() {}

    /** Open the QRZ lookup screen for a callsign. */
    static void showQrzFragment(Fragment fragment, String callsign) {
        NavHostFragment navHostFragment = (NavHostFragment) fragment.requireActivity().getSupportFragmentManager().findFragmentById(R.id.fragmentContainerView);
        assert navHostFragment != null;
        Bundle bundle = new Bundle();
        bundle.putString(QRZ_Fragment.CALLSIGN_PARAM, callsign);
        navHostFragment.getNavController().navigate(R.id.QRZ_Fragment, bundle);
    }

    /** Open the log tab filtered by a callsign. */
    static void navigateToLogFragment(Fragment fragment, MainViewModel mainViewModel, String callsign) {
        mainViewModel.queryKey = callsign;
        ((MainActivity) fragment.requireActivity()).openTab(R.id.menu_nav_history);
    }
}
