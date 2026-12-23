package radio.yl3ask.ft8yl.ui;

import radio.yl3ask.ft8yl.RadioState;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;
/**
 * Calling screen.
 * @author BGY70Z
 * @date 2023-03-20
 * @date 2025-09-02 Remove Native BV6LC
 */

import android.annotation.SuppressLint;
import android.content.res.Configuration;
import android.os.Bundle;


import android.util.Log;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;



import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import radio.yl3ask.ft8yl.RadioSession;

import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.databinding.FragmentMyCallingBinding;
import radio.yl3ask.ft8yl.timer.UtcTimer;





public class MyCallingFragment extends Fragment {
    private static final String TAG = "MyCallingFragment";
    private FragmentMyCallingBinding binding;
    private MainViewModel mainViewModel;

    private RecyclerView transmitRecycleView;

    private CallingListAdapter transmitCallListAdapter;


	private boolean isSpinnerTouched = false; // flag: tracks whether the Spinner was tapped
	//private boolean isSystemTriggered = false; // marks system-triggered changes

    //}


    /**
     * Call the sender immediately
     *
     * @param message message
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    private void doCallNow(Ft8Message message) {
        mainViewModel.calls.callSender(message);
    }

	@Override
	public void onCreateContextMenu(@NonNull android.view.ContextMenu menu,
									@NonNull View v,
									android.view.ContextMenu.ContextMenuInfo menuInfo) {
		super.onCreateContextMenu(menu, v, menuInfo);
		// Nothing to add here; the Adapter already builds the items via menuListener
		Log.d(TAG, "📋 onCreateContextMenu called"); 
	}


    /**
     * Menu selection (long-press callsign menu)
     *
     * @param item menu item
     * @return whether handled
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    @Override
    public boolean onContextItemSelected(@NonNull MenuItem item) {

        int position = (int) item.getActionView().getTag();
        Ft8Message ft8Message = transmitCallListAdapter.getMenuMessage(position);
        if (ft8Message == null) return super.onContextItemSelected(item);
        
		
        switch (item.getItemId()) {
            case 1://time slot opposite to the sender!
                Log.d(TAG, "Call: " + ft8Message.getCallsignTo());
                mainViewModel.calls.callTarget(ft8Message);
                break;

            case 3:
                Log.d(TAG, "Call: " + ft8Message.getCallsignFrom());
                mainViewModel.calls.callSender(ft8Message);
                break;

            case 4://reply
                Log.d(TAG, "Reply: " + ft8Message.getCallsignFrom());
                mainViewModel.calls.reply(ft8Message);
                break;

            default:
                CallingListActions.onLookupItemSelected(this, mainViewModel, item.getItemId(), ft8Message);
                break;


        }

		return true;
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) 
	{
		Log.d(TAG, "onCreateView");	

		mainViewModel = RadioSession.host(this);
		
		
        binding = FragmentMyCallingBinding.inflate(inflater, container, false);

		
        //Show the spectrum in landscape
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            binding.messageSpectrumView.run(mainViewModel, this);
        }
        // Landscape shows the waterfall as a collapsible pane left of the list.
        if (binding.listArea != null) {
            new SplitPane(SplitPane.WATERFALL, binding.messageSpectrumView,
                    R.string.show_waterfall, R.string.hide_waterfall, true,
                    SplitPane.margins(binding.listArea), java.util.Collections.emptyList(), 0.5f, true);
        }



        //Followed message list
        transmitRecycleView = binding.transmitRecycleView;
        transmitCallListAdapter = new CallingListAdapter(this.getContext(), mainViewModel
                , mainViewModel::removeFromCalling, CallingListAdapter.ShowMode.MY_CALLING);
        transmitRecycleView.setLayoutManager(new LinearLayoutManager(requireContext()));
        transmitRecycleView.setAdapter(transmitCallListAdapter);
        transmitRecycleView.addItemDecoration(new SlotHeaderDecoration(transmitCallListAdapter));
        EmptyLogo.behind(transmitRecycleView, () -> true);


        //Message list swipe, for quick calling
        initRecyclerViewAction();
        //Menu
		registerForContextMenu(transmitRecycleView);

        //Show UTC time
        mainViewModel.timerSec.observe(getViewLifecycleOwner(), new Observer<Long>() {
            @Override
            public void onChanged(Long aLong) {
				binding.mycallToolsBar.timerTextView.setText( UtcTimer.getTimeStr(aLong) );
            }
        });
        // Show the transmit audio frequency
        GeneralVariables.mutableBaseFrequency.observe(getViewLifecycleOwner(), new Observer<Float>() {
            @SuppressLint("DefaultLocale")
            @Override
            public void onChanged(Float aFloat) {
                binding.mycallToolsBar.baseFrequencyTextView.setText(String.format(
                        GeneralVariables.getStringFromResource(R.string.sound_frequency_is), aFloat));
            }
        });

	
        //Show the current transmit time slot
        mainViewModel.ft8TransmitSignal.mutableSequential.observe(getViewLifecycleOwner(), new Observer<Integer>() {
            @SuppressLint("DefaultLocale")
            @Override
            public void onChanged(Integer sequential) {
                binding.mycallToolsBar.transmittingSequentialTextView.setText(
                        String.format((RadioState.current().isFT4 ? "FT4 " : "FT8 " ) + GeneralVariables.getStringFromResource(R.string.transmission_sequence)
                                , sequential ,UtcTimer.getNowSequential()  ));
								
								
            }
        });

        GeneralVariables.mutableSwr.observe(getViewLifecycleOwner(), swr -> {
            boolean available = swr != null && Float.isFinite(swr) && swr >= 1f;
            binding.mycallToolsBar.transmittingSwrTextView.setVisibility(available ? View.VISIBLE : View.GONE);
            if (available) binding.mycallToolsBar.transmittingSwrTextView.setText(
                    getString(R.string.calling_swr_reading, swr));
        });

        //Start transmit button

        // Refresh when the transmit list changes
        mainViewModel.transmitRow.observe(getViewLifecycleOwner(), row -> {
            transmitCallListAdapter.setTransmitRow(row);
            if (row != null && row.transmitDoneAt == 0)
                transmitRecycleView.scrollToPosition(transmitCallListAdapter.getItemCount() - 1);
        });
        StateFlows.observe(getViewLifecycleOwner(), mainViewModel.callingRows, rows -> {
                binding.decoderCounterTextView.setText(String.format(
                        GeneralVariables.getStringFromResource(R.string.message_count)
						, GeneralVariables.qsoCnt // QSO count
                        , rows.size()));
                transmitCallListAdapter.refresh(rows);

                //Auto-scroll up when the list overflows slightly at the bottom
                if (transmitRecycleView.computeVerticalScrollRange()
                        - transmitRecycleView.computeVerticalScrollExtent()
                        - transmitRecycleView.computeVerticalScrollOffset() < 300) {
                    transmitRecycleView.scrollToPosition(transmitCallListAdapter.getItemCount() - 1);
                }
        });

        //Clear the transmit message list
        binding.mycallToolsBar.clearMycallListImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                mainViewModel.clearTransmittingMessage();
            }
        });
		
		
        binding.mycallToolsBar.getRoot().setOnClickListener(new View.OnClickListener() { //top toolbar
            @Override
            public void onClick(View view) {
                settings().setSimpleCallItemMode(!preferences().simpleCallItemMode);
                transmitRecycleView.setAdapter(transmitCallListAdapter);
                transmitCallListAdapter.refresh(mainViewModel.callingRows.getValue());
                transmitRecycleView.scrollToPosition(transmitCallListAdapter.getItemCount() - 1);
                if (preferences().simpleCallItemMode){
                    ToastMessage.show(GeneralVariables.getStringFromResource(R.string.message_list_simple_mode));
                }else {
                    ToastMessage.show(GeneralVariables.getStringFromResource(R.string.message_list_standard_mode));
                }
            }
        });


		
		// Redraw
		binding.mycallToolsBar.transmittingSequentialTextView.setText(
                        (RadioState.current().isFT4 ? "FT4 " : "FT8 " ) ) ;

        return binding.getRoot();
    }
	
    /**
     * Set list swipe actions (swipe left)
     */
    private void initRecyclerViewAction() {
        new ItemTouchHelper(new CallingListActions.SwipeCallback(this, transmitCallListAdapter) {
            //@RequiresApi(api = Build.VERSION_CODES.N)
            @SuppressLint("NotifyDataSetChanged")
            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                if (direction == ItemTouchHelper.START) { //Slide Left to Call
                    Ft8Message message = transmitCallListAdapter.getMessageByViewHolder(viewHolder);
                    if (message != null) {
                        mainViewModel.calls.callSender(message);
                    }
                    transmitCallListAdapter.notifyItemChanged(viewHolder.getAdapterPosition());
                }
                if (direction == ItemTouchHelper.END) { // hide: off the list, and out of auto-calling for a while
                    Ft8Message hidden = transmitCallListAdapter.getMessageByViewHolder(viewHolder);
                    mainViewModel.calls.hide(hidden);
                    transmitCallListAdapter.deleteMessage(viewHolder.getAdapterPosition());
                }
            }
        }).attachToRecyclerView(binding.transmitRecycleView);
    }
	
	@Override
	public void onDestroyView() {
		super.onDestroyView();

		// Stop Recorder and Timer
		//}
		//}

		// Unbind the Adapter from the RecyclerView
		if (transmitRecycleView != null) {
			transmitRecycleView.setAdapter(null);
		}

		transmitCallListAdapter = null;
		transmitRecycleView = null;

		binding = null; // already done; this is correct
	}
		
	
}