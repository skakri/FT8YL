package radio.yl3ask.ft8yl.ui;

import android.graphics.Canvas;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.CallingCommands;
import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainActivity;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;

/** Actions shared by the fragments that show a {@link CallingListAdapter}. */
public final class CallingListActions {
    private CallingListActions() {}

    /**
     * A tap in the long-press menu of a calling list, on the message it was opened on: "to" is the
     * station that message calls, "from" the one that sent it.
     */
    static void onMenuItem(Fragment fragment, MainViewModel mainViewModel, int itemId, Ft8Message message) {
        switch (itemId) {
            case 0:
                mainViewModel.addFollowCallsign(message.getCallsignTo());
                break;
            case 1: // in the slot opposite to the sender's
                mainViewModel.calls.callTarget(message);
                break;
            case 2:
                mainViewModel.addFollowCallsign(message.getCallsignFrom());
                break;
            case 3:
                mainViewModel.calls.callSender(message);
                break;
            case 4:
                mainViewModel.calls.reply(message);
                break;
            case 5:
                showQrzFragment(fragment, message.getCallsignTo());
                break;
            case 6:
                showQrzFragment(fragment, message.getCallsignFrom());
                break;
            case 7:
                navigateToLogFragment(fragment, mainViewModel, message.getCallsignTo());
                break;
            case 8:
                navigateToLogFragment(fragment, mainViewModel, message.getCallsignFrom());
                break;
        }
    }

    /** Open the QRZ lookup screen for a callsign. */
    private static void showQrzFragment(Fragment fragment, String callsign) {
        NavHostFragment navHostFragment = (NavHostFragment) fragment.requireActivity().getSupportFragmentManager().findFragmentById(R.id.fragmentContainerView);
        assert navHostFragment != null;
        Bundle bundle = new Bundle();
        bundle.putString(QRZ_Fragment.CALLSIGN_PARAM, callsign);
        navHostFragment.getNavController().navigate(R.id.QRZ_Fragment, bundle);
    }

    /** Open the log tab filtered by a callsign. */
    private static void navigateToLogFragment(Fragment fragment, MainViewModel mainViewModel, String callsign) {
        new androidx.lifecycle.ViewModelProvider(fragment.requireActivity()).get(LogViewModel.class).search(callsign);
        ((MainActivity) fragment.requireActivity()).openTab(R.id.menu_nav_history);
    }

    /** Swipes on a calling list: left (START) calls the station, right (END) hides it. */
    public static final class SwipeCallback extends ItemTouchHelper.SimpleCallback {
        private final MainViewModel mainViewModel;
        private final CallingListAdapter adapter;

        public SwipeCallback(MainViewModel mainViewModel, CallingListAdapter adapter) {
            super(ItemTouchHelper.ANIMATION_TYPE_DRAG, ItemTouchHelper.START | ItemTouchHelper.END);
            this.mainViewModel = mainViewModel;
            this.adapter = adapter;
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
            int position = viewHolder.getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION) return;
            Ft8Message row = adapter.getMessageByViewHolder(viewHolder);
            if (row != null && !row.isEarlyDecode) {
                if (direction == ItemTouchHelper.END) { // off the list, and out of auto-calling for a while
                    mainViewModel.calls.hide(row);
                    adapter.deleteMessage(position);
                    return;
                }
                if (CallingCommands.callable(row)) mainViewModel.calls.callSender(row);
            }
            adapter.notifyItemChanged(position); // slide the row back
        }

        /** Our own transmit row and early decodes can be neither called nor hidden. */
        @Override
        public int getSwipeDirs(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
            Ft8Message row = adapter.getMessageByViewHolder(viewHolder);
            if (row == null || row.isTransmitRow || row.isEarlyDecode) return 0;
            return super.getSwipeDirs(recyclerView, viewHolder);
        }

        @Override
        public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder
                , @NonNull RecyclerView.ViewHolder target) {
            return false;
        }

        @Override
        public void onChildDraw(@NonNull Canvas c, @NonNull RecyclerView recyclerView
                , @NonNull RecyclerView.ViewHolder viewHolder, float dX, float dY
                , int actionState, boolean isCurrentlyActive) {
            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive);
            Ft8Message message = adapter.getMessageByViewHolder(viewHolder);
            if (dX == 0 || message == null || message.getCallsignFrom().equals("<...>")) return;
            // Cover only the message card, not the slot header above it.
            View row = viewHolder.itemView;
            View card = viewHolder instanceof CallingListAdapter.CallingListItemHolder
                    ? ((CallingListAdapter.CallingListItemHolder) viewHolder).callListCardView : row;
            (dX > 0 ? SwipeActionRenderer.HIDE : SwipeActionRenderer.CALL)
                    .draw(c, recyclerView.getContext(), row, card, dX);
        }
    }
}
