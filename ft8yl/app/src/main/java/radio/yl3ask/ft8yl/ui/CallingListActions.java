package radio.yl3ask.ft8yl.ui;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainActivity;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;

/** Actions shared by the fragments that show a {@link CallingListAdapter}. */
final class CallingListActions {
    private CallingListActions() {}

    /** Follow a callsign and add the message to the followed (transmit) list. */
    static void follow(MainViewModel mainViewModel, Ft8Message message, String callsign) {
        mainViewModel.addFollowCallsign(callsign);
        synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.add(message); }
    }

    /** Call the message's target; the slot is opposite to the sender's. */
    static void callTo(MainViewModel mainViewModel, Ft8Message message) {
        int otherSeq = (message.getSequence() + 1) % 2; // the other station's slot
        mainViewModel.ft8TransmitSignal.callToCallSign(
                message.getCallsignTo(),
                otherSeq,
                true, // transmit on the opposite side to the other station
                message.snr,
                message.freq_hz
        );
        mainViewModel.ft8TransmitSignal.transmitNow();
    }

    /** Call the message's sender and arm transmitting. */
    static void callFrom(MainViewModel mainViewModel, Ft8Message message) {
        int otherSeq = (message.getSequence()) % 2; // the other station's slot
        mainViewModel.ft8TransmitSignal.callToCallSign(
                message.getCallsignFrom(),
                otherSeq,
                true, // transmit on the opposite side to the other station
                message.snr,
                message.freq_hz
        );
        mainViewModel.ft8TransmitSignal.transmitNow();
        mainViewModel.ft8TransmitSignal.setActivated(true);
    }

    /** Reply to the message's sender; if transmitting was off, arm it and follow the message. */
    static void reply(MainViewModel mainViewModel, Ft8Message message) {
        if (!mainViewModel.ft8TransmitSignal.isActivated()) {
            mainViewModel.ft8TransmitSignal.setActivated(true);
            synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.add(message); }
        }
        mainViewModel.ft8TransmitSignal.setTransmit(message.getFromCallTransmitCallsign()
                , -1, message.extraInfo);
        mainViewModel.ft8TransmitSignal.transmitNow();
    }

    /**
     * Handle the QRZ (5, 6) and log (7, 8) lookup items of the calling list context menu,
     * for the message's target (to) and sender (from). Other item ids are ignored.
     */
    static void onLookupItemSelected(Fragment fragment, MainViewModel mainViewModel, int itemId, Ft8Message message) {
        switch (itemId) {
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
        mainViewModel.queryKey = callsign;
        ((MainActivity) fragment.requireActivity()).openTab(R.id.menu_nav_history);
    }

    /**
     * Swipe handling for a calling list: swipe left (START) calls, swipe right (END) deletes.
     * Subclasses decide what a swipe does; this draws the call/delete background.
     */
    abstract static class SwipeCallback extends ItemTouchHelper.SimpleCallback {
        private final Fragment fragment;
        final CallingListAdapter adapter;

        SwipeCallback(Fragment fragment, CallingListAdapter adapter) {
            super(ItemTouchHelper.ANIMATION_TYPE_DRAG, ItemTouchHelper.START | ItemTouchHelper.END);
            this.fragment = fragment;
            this.adapter = adapter;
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
            android.content.Context context = fragment.requireContext();
            boolean delete = dX > 0; // swipe right hides the station; it deletes nothing
            // Theme colours (light and dark): call uses the accent, hide a neutral surface.
            int backgroundColor = ContextCompat.getColor(context, delete ? R.color.ui_selected_surface : R.color.ui_accent);
            Drawable icon = ContextCompat.getDrawable(context,
                    delete ? R.drawable.lucide_eye_off : R.drawable.lucide_send_alert);
            if (icon == null) return;
            icon = icon.mutate();
            icon.setTint(ContextCompat.getColor(context, delete ? R.color.ui_icon : R.color.ui_on_accent));

            // Cover only the message card, not the slot header above it.
            View itemView = viewHolder.itemView;
            View card = viewHolder instanceof CallingListAdapter.CallingListItemHolder
                    ? ((CallingListAdapter.CallingListItemHolder) viewHolder).callListCardView : itemView;
            int top = itemView.getTop() + (card == itemView ? 0 : card.getTop());
            int bottom = top + card.getHeight();
            int left = delete ? itemView.getLeft() : itemView.getRight() + (int) dX;
            int right = delete ? itemView.getLeft() + (int) dX : itemView.getRight();
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setColor(backgroundColor);
            c.drawRect(left, top, right, bottom, paint);

            float density = context.getResources().getDisplayMetrics().density;
            int size = Math.min((int) (20 * density), card.getHeight() - (int) (4 * density));
            int margin = (int) (16 * density);
            int iconTop = top + (card.getHeight() - size) / 2;
            int iconLeft = delete ? itemView.getLeft() + margin : itemView.getRight() - margin - size;
            // Only draw the icon once the row has moved far enough to show it whole.
            if (Math.abs(dX) > margin + size) {
                icon.setBounds(iconLeft, iconTop, iconLeft + size, iconTop + size);
                icon.draw(c);
            }
        }
    }
}
