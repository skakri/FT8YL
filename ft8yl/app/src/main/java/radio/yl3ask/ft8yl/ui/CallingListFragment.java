package radio.yl3ask.ft8yl.ui;
/**
 * Decode screen
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;

import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;


import radio.yl3ask.ft8yl.MainActivity;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.databinding.FragmentCallingListBinding;
import radio.yl3ask.ft8yl.timer.UtcTimer;

import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;

import java.util.ArrayList;

import androidx.constraintlayout.widget.ConstraintLayout;

public class CallingListFragment extends Fragment {
    private static final String TAG = "[CallingListFragment]";

    private FragmentCallingListBinding binding;
    private RecyclerView callListRecyclerView;
    private CallingListAdapter callingListAdapter;
    private MainViewModel mainViewModel;
	

	private ArrayList<Ft8Message> previousMessageList = new ArrayList<>();
	private ItemTouchHelper itemTouchHelper;

	private boolean spectrumStarted = false;

    @SuppressLint("NotifyDataSetChanged")
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
		Log.d(TAG, "onCreateView");						 
        // Inflate the layout for this fragment
		mainViewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);
		
        binding = FragmentCallingListBinding.inflate(inflater, container, false);

		// Fully disable automatic state saving for this Fragment
		View root = binding.getRoot();
		root.setSaveEnabled(false);
		root.setSaveFromParentEnabled(false);
		disableSaveStateRecursive((ViewGroup) root);
			
		
        callListRecyclerView = binding.callingListRecyclerView;

        //callingListAdapter = new CallingListAdapter(this.getContext(), mainViewModel
		//callingListAdapter = new CallingListAdapter(requireContext().getApplicationContext(), mainViewModel
		callingListAdapter = new CallingListAdapter(requireContext(), mainViewModel
        , mainViewModel.ft8Messages, CallingListAdapter.ShowMode.CALLING_LIST);

        callListRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        callListRecyclerView.setAdapter(callingListAdapter);
        callListRecyclerView.addItemDecoration(new SlotHeaderDecoration(callingListAdapter));
        callingListAdapter.refresh(mainViewModel.getDecodeDisplayMessages());
        callListRecyclerView.scrollToPosition(callingListAdapter.getItemCount() - 1);
		
		callListRecyclerView.setSaveEnabled(false); // BV6LC do not persist RecyclerView state:


        //requireActivity().registerForContextMenu(callListRecyclerView); //register menu
		if (callListRecyclerView != null) {
			requireActivity().registerForContextMenu(callListRecyclerView);
			                  
		}

        
		// Test hiding the waterfall here first

        //Callsign swipe, for quick calling
        initRecyclerViewAction();

        //Listen button
        binding.callingListToolsBar.timerImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (mainViewModel.hamRecorder.isRunning()) {
                    mainViewModel.hamRecorder.stopRecord();
                    mainViewModel.ft8TransmitSignal.setActivated(false);
                } else {
                    mainViewModel.hamRecorder.startRecord();
                }
            }
        });
        //Clear button
        binding.callingListToolsBar.clearCallingListImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                mainViewModel.clearFt8MessageList();
                callingListAdapter.refresh(mainViewModel.getDecodeDisplayMessages());
                mainViewModel.mutable_Decoded_Counter.setValue(0);
            }
        });
        //Observe the decode count
        mainViewModel.mutable_Decoded_Counter.observe(getViewLifecycleOwner(), new Observer<Integer>() {
            @SuppressLint("DefaultLocale")
            @Override
            public void onChanged(Integer integer) {
                binding.decoderCounterTextView.setText(
                        String.format(GeneralVariables.getStringFromResource(R.string.message_count_count)
                                , mainViewModel.currentDecodeCount, mainViewModel.ft8Messages.size()));


            }
        });

		// BV6LC 
        mainViewModel.mutableFt8MessageList.observe(getViewLifecycleOwner(), messages -> refreshDecodeRows());
        mainViewModel.getEarlyFt8RowsChanged().observe(getViewLifecycleOwner(), changed -> refreshDecodeRows());
        mainViewModel.transmitRow.observe(getViewLifecycleOwner(), row -> {
            callingListAdapter.setTransmitRow(row);
            if (row != null && row.transmitDoneAt == 0)
                callListRecyclerView.scrollToPosition(callingListAdapter.getItemCount() - 1);
        });

        // Follow the UTC clock
        mainViewModel.timerSec.observe(getViewLifecycleOwner(), new Observer<Long>() {
            @Override
            public void onChanged(Long aLong) {
				binding.callingListToolsBar.timerTextView.setText(  UtcTimer.getTimeStr(aLong));
            }
        });

        //Observe the time offset
        mainViewModel.mutableTimerOffset.observe(getViewLifecycleOwner(), new Observer<Float>() {
            @SuppressLint("DefaultLocale")
            @Override
            public void onChanged(Float aFloat) {
                binding.callingListToolsBar.timeOffsetTextView.setText(String.format(
                        getString(R.string.average_offset_seconds), aFloat));
            }
        });

        //Show the Maidenhead grid
        GeneralVariables.mutableMyMaidenheadGrid.observe(getViewLifecycleOwner(), new Observer<String>() {
            @Override
            public void onChanged(String s) {
                binding.callingListToolsBar.maidenheadTextView.setText(String.format(
                        getString(R.string.my_grid), s));
            }
        });

        //Observe whether decoding is in progress
        mainViewModel.mutableIsDecoding.observe(getViewLifecycleOwner(), new Observer<Boolean>() {
            @Override
            public void onChanged(Boolean aBoolean) {
                if (aBoolean) {
                    binding.callingListToolsBar.isDecodingTextView.setText(getString(R.string.decoding));
                }
            }
        });
		
		mainViewModel.getDecodeDurationMs().observe(
				getViewLifecycleOwner(),
				new Observer<Long>() {
					@SuppressLint("DefaultLocale")
					@Override
					public void onChanged(Long timeMs) {
						if (timeMs == null) return;

						binding.callingListToolsBar.isDecodingTextView.setText(
								String.format(
										(GeneralVariables.isFT4 ? "FT4 " : "FT8 ")
												+ getString(R.string.decoding_takes_milliseconds),
										timeMs
								)
						);
					}
				}
		);

		//Observe decode duration

        //Show recording state with a blinking animation
        mainViewModel.mutableIsRecording.observe(getViewLifecycleOwner(), new Observer<Boolean>() {
            @Override
            public void onChanged(Boolean aBoolean) {
                if (GeneralVariables.connectMode == ConnectMode.DIGIBRIG) {
                    binding.callingListToolsBar.timerImageButton.setImageResource(R.drawable.lucide_radio);
                    binding.callingListToolsBar.timerImageButton.setContentDescription(getString(R.string.digibrig_audio_toggle));
                    if (Boolean.TRUE.equals(aBoolean)) {
                        binding.callingListToolsBar.timerImageButton.setAnimation(AnimationUtils.loadAnimation(getContext(), R.anim.view_blink));
                    } else {
                        binding.callingListToolsBar.timerImageButton.setAnimation(null);
                    }
                    return;
                }
                if (aBoolean) {
					if ( (GeneralVariables.controlMode == ControlMode.CAT) &&  
					     (GeneralVariables.connectMode == ConnectMode.BLUE_TOOTH) ){
						if( (GeneralVariables.btListen) /*|| (mainViewModel.isBTConnected())*/ ){
							binding.callingListToolsBar.timerImageButton.setImageResource(R.drawable.lucide_bluetooth);
						}
						else
						{
							
							mainViewModel.connectBluetoothRig(requireContext().getApplicationContext(), GeneralVariables.btName);
							
							binding.callingListToolsBar.timerImageButton.setImageResource(R.drawable.lucide_mic_alert);
						}
					}
					else
					{
						//if (GeneralVariables.btListen) BV6LC when recording and not on Bluetooth
						//  mainViewModel.setBlueToothOff(); BV6LC
					  
						binding.callingListToolsBar.timerImageButton.setImageResource(R.drawable.lucide_mic_alert);
					}
                    binding.callingListToolsBar.timerImageButton.setAnimation(AnimationUtils.loadAnimation(getContext()
                            , R.anim.view_blink));
                } else {
                    if (mainViewModel.hamRecorder.isRunning()) {
                        binding.callingListToolsBar.timerImageButton.setImageResource(R.drawable.lucide_mic);
                    } else {
                        binding.callingListToolsBar.timerImageButton.setImageResource(R.drawable.lucide_mic_off);
                    }
                    binding.callingListToolsBar.timerImageButton.setAnimation(null);
                }
            }
        });

        //Toggle compact and standard mode
        binding.callingListToolsBar.getRoot().setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                GeneralVariables.simpleCallItemMode=!GeneralVariables.simpleCallItemMode;
                callListRecyclerView.setAdapter(callingListAdapter);
                callingListAdapter.refresh(mainViewModel.getDecodeDisplayMessages());
                callListRecyclerView.scrollToPosition(callingListAdapter.getItemCount() - 1);
                if (GeneralVariables.simpleCallItemMode){
                    ToastMessage.show(GeneralVariables.getStringFromResource(R.string.message_list_simple_mode));
                }else {
                    ToastMessage.show(GeneralVariables.getStringFromResource(R.string.message_list_standard_mode));
                }
            }
        });
		
		// Refresh the view
		binding.callingListToolsBar.isDecodingTextView.setText(
                        (GeneralVariables.isFT4 ? "FT4 " : "FT8 " ) );
		

        return binding.getRoot();
    }
	
	
	@Override
	public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		// Safeguard 1: start the spectrum once layout is done (runs once)
		if (binding != null && binding.spectrumView != null) {
			binding.spectrumView.addOnLayoutChangeListener(
				new View.OnLayoutChangeListener() {
					@Override
					public void onLayoutChange(
						View v, int l, int t, int r, int b,
						int oldL, int oldT, int oldR, int oldB
					) {
						if ( v.getWidth() > 0 && v.getHeight() > 0) {
							Log.d(TAG, "Spectrum layout ready, start from OnLayoutChange");
							startSpectrumIfReady();
							v.removeOnLayoutChangeListener(this); // run once only
						}
					}
				}
			);
		}


		startSpectrumIfReady();
		
		
	}

	@Override
	public void onResume() {
		super.onResume();
		startSpectrumIfReady();

	}
	
	@Override
	public void onPause() {
		super.onPause();

		
	}

    /**
     * Set list swipe actions
     */
    private void refreshDecodeRows() {
        ArrayList<Ft8Message> rows = mainViewModel.getDecodeDisplayMessages();
        if (rows.equals(previousMessageList)) return;
        previousMessageList.clear();
        previousMessageList.addAll(rows);
        callingListAdapter.refresh(mainViewModel.getDecodeDisplayMessages());

        if (!rows.isEmpty() && callListRecyclerView.computeVerticalScrollRange()
                - callListRecyclerView.computeVerticalScrollExtent()
                - callListRecyclerView.computeVerticalScrollOffset() < 500) {
            callListRecyclerView.scrollToPosition(callingListAdapter.getItemCount() - 1);
        }
    }

    private void initRecyclerViewAction() {
        itemTouchHelper = new ItemTouchHelper(new CallingListActions.SwipeCallback(this, callingListAdapter) {

            //@RequiresApi(api = Build.VERSION_CODES.N)
            @SuppressLint("NotifyDataSetChanged")
            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                Ft8Message row = callingListAdapter.getMessageByViewHolder(viewHolder);
                if (row == null || row.isEarlyDecode) {
                    int position = viewHolder.getBindingAdapterPosition();
                    if (position != RecyclerView.NO_POSITION) callingListAdapter.notifyItemChanged(position);
                    return;
                }
                if (direction == ItemTouchHelper.START) {//call
                    Ft8Message message = callingListAdapter.getMessageByViewHolder(viewHolder);
                    if (message != null) {
                        //Cannot call ourselves
                        if (!message.getCallsignFrom().equals("<...>")
                                //&& !message.getCallsignFrom().equals(GeneralVariables.myCallsign)
                                && !GeneralVariables.checkIsMyCallsign(message.getCallsignFrom())
                                && !(message.i3 == 0 && (message.n3 == 0 || message.n3 == 5))) {//telemetry and free text cannot be called
							
							mainViewModel.ft8TransmitSignal.callToCallSign(message.getCallsignFrom(), message.getSequence(),true,message.snr,message.freq_hz);
							mainViewModel.ft8TransmitSignal.transmitNow();
							mainViewModel.ft8TransmitSignal.setActivated(true);
							navigateToMyCallFragment();//go to the transmit screen
							
							
                        } else {
                            callingListAdapter.notifyItemChanged(viewHolder.getAdapterPosition());
                        }
                    }
                }
                if (direction == ItemTouchHelper.END) { // hide: off the list, and out of auto-calling for a while
                    if (!row.isTransmitRow) GeneralVariables.hideCallsign(row.getCallsignFrom());
                    callingListAdapter.deleteMessage(viewHolder.getAdapterPosition());
                }


            }
        });
		itemTouchHelper.attachToRecyclerView(binding.callingListRecyclerView);
    }

    /**
     * Call the sender immediately
     *
     * @param message message
     */
    //@RequiresApi(api = Build.VERSION_CODES.N)
    private boolean doCallNow(Ft8Message message) {

        if (!mainViewModel.ft8TransmitSignal.isActivated()) {
            mainViewModel.ft8TransmitSignal.setActivated(true);
            synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.add(message); } // add to the watched list
        }
        //Call the sender
        mainViewModel.ft8TransmitSignal.setTransmit(message.getFromCallTransmitCallsign()
                , 1, message.extraInfo);
        mainViewModel.ft8TransmitSignal.transmitNow();
        GeneralVariables.resetLaunchSupervision();//reset launch supervision
        navigateToMyCallFragment();//go to the transmit screen
        return true;
    }

    /**
     * Go to the transmit screen
     */
    private void navigateToMyCallFragment() {
        ((MainActivity) requireActivity()).openTab(R.id.menu_nav_mycalling);//go to the transmit screen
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
        int position = (int) item.getActionView().getTag();
        Ft8Message ft8Message = callingListAdapter.getMenuMessage(position);
        if (ft8Message == null) return super.onContextItemSelected(item);

        switch (item.getItemId()) {
            case 0: //follow
                Log.d(TAG, "Follow: " + ft8Message.getCallsignTo());
                CallingListActions.follow(mainViewModel, ft8Message, ft8Message.getCallsignTo());
                break;
            case 1://time slot opposite to the sender!
                Log.d(TAG, "Call: " + ft8Message.getCallsignTo());
				//if(GeneralVariables.autoAddFollow){ //auto-save requested
				//} BV6LC changed approach
                if (!mainViewModel.ft8TransmitSignal.isActivated()) {
                    mainViewModel.ft8TransmitSignal.setActivated(true);
                    synchronized (GeneralVariables.transmitMessages) { GeneralVariables.transmitMessages.add(ft8Message); } // add to the watched list
                    GeneralVariables.resetLaunchSupervision();//reset launch supervision
                }
                CallingListActions.callTo(mainViewModel, ft8Message);
				mainViewModel.ft8TransmitSignal.setActivated(true);

                navigateToMyCallFragment();//go to the transmit screen
                break;
            case 2:
                Log.d(TAG, "Follow: " + ft8Message.getCallsignFrom());
                CallingListActions.follow(mainViewModel, ft8Message, ft8Message.getCallsignFrom());
                break;
            case 3:
                Log.d(TAG, "Call: " + ft8Message.getCallsignFrom());
                CallingListActions.callFrom(mainViewModel, ft8Message);
				navigateToMyCallFragment();//go to the transmit screen
                break;

            case 4://reply
                Log.d(TAG, "Reply: " + ft8Message.getCallsignFrom());
				//if(GeneralVariables.autoAddFollow){ //auto-save requested
				//} BV6LC changed approach
                CallingListActions.reply(mainViewModel, ft8Message);
                GeneralVariables.resetLaunchSupervision();//reset launch supervision
                navigateToMyCallFragment();//go to the transmit screen
                break;
            default:
                CallingListActions.onLookupItemSelected(this, mainViewModel, item.getItemId(), ft8Message);
                break;

        }

        return super.onContextItemSelected(item);
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
		
		
		// 1. Detach the RecyclerView adapter to avoid leaking the Context
		if (callListRecyclerView != null) {
			callListRecyclerView.setAdapter(null);
		}

		callListRecyclerView.setLayoutManager(null);
		
		if (itemTouchHelper != null) {
			itemTouchHelper.attachToRecyclerView(null);
			itemTouchHelper = null;
		}		
		
		// Remove all LiveData observers
		mainViewModel.mutable_Decoded_Counter.removeObservers(getViewLifecycleOwner());
		mainViewModel.mutableFt8MessageList.removeObservers(getViewLifecycleOwner());
		mainViewModel.timerSec.removeObservers(getViewLifecycleOwner());
		mainViewModel.mutableTimerOffset.removeObservers(getViewLifecycleOwner());
		mainViewModel.mutableIsRecording.removeObservers(getViewLifecycleOwner());
		mainViewModel.mutableIsDecoding.removeObservers(getViewLifecycleOwner());
		
		
		if (mainViewModel.ft8SignalListener != null
			&& mainViewModel.getDecodeDurationMs() != null) {
				mainViewModel.getDecodeDurationMs().removeObservers(getViewLifecycleOwner());
				
				
			}
		
		GeneralVariables.mutableMyMaidenheadGrid.removeObservers(getViewLifecycleOwner());


		// 3. Other: null out ContextMenu, listener, binding
		requireActivity().unregisterForContextMenu(callListRecyclerView);
		callListRecyclerView = null;
		previousMessageList.clear();
		binding.callingListToolsBar.timerImageButton.clearAnimation();

		// Release CallingListAdapter
		if (callingListAdapter != null) {
			callingListAdapter.release();
			callingListAdapter = null;
		}
		
		binding.callingListToolsBar.timerImageButton.setOnClickListener(null);
		binding.callingListToolsBar.clearCallingListImageButton.setOnClickListener(null);
		binding.callingListToolsBar.getRoot().setOnClickListener(null);
				

		if (binding != null && binding.spectrumView != null) {
			binding.spectrumView.stop();
		}
		spectrumStarted = false;

		// 5. Release binding last
		
		
		binding = null;
    }
	
	//  Walk all child views and disable saveEnabled on each
	private void disableSaveStateRecursive(ViewGroup vg) {
		for (int i = 0; i < vg.getChildCount(); i++) {
			View v = vg.getChildAt(i);
			v.setSaveEnabled(false);
			if (v instanceof ViewGroup) {
				disableSaveStateRecursive((ViewGroup) v);
			}
		}
	}

	private void startSpectrumIfReady() {
		if (spectrumStarted) return;

		if (!isAdded() || binding == null || binding.spectrumView == null) return;

		// (2) Wait until the Guideline-driven layout is done
		binding.spectrumView.post(() -> {

			if (binding == null || spectrumStarted) return;

			int w = binding.spectrumView.getWidth();
			int h = binding.spectrumView.getHeight();

			if (w <= 0 || h <= 0) {
				// layout not ready -> retry later
				Log.w(TAG, "spectrum view size=0, retry in 100ms");
				binding.spectrumView.postDelayed(() -> startSpectrumIfReady(), 100);
				return;
			}

			Log.d(TAG, "start spectrum safely w=" + w + " h=" + h);
			spectrumStarted = true; // important
			binding.spectrumView.run(
				mainViewModel,
				this,
				binding.spectrumView.getRenderOptions()
			);
		});
	}	

}