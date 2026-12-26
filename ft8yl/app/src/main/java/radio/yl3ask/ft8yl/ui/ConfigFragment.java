package radio.yl3ask.ft8yl.ui;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;
/**
 * Settings screen.
 * @author BGY70Z
 * @date 2023-03-20
 * @date 2025/7/2 BV6LC added onDestroyView
 * @date 2025/7/12 BV6LC extended onDestroyView
 *   1. unbind all Spinners from their adapters and null the adapter references
 *   2. remove the LocationListener if registered
 *   3. remove the ScrollView listener
 * @date 2025/7/13 BV6LC scrollHandler
 * @date 2025/8/16 BV6LC added FREE/TEXT/SWR alert help
 */

import radio.yl3ask.ft8yl.digibrig.HamlibModels;


import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.Spinner;


import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;

import radio.yl3ask.ft8yl.RadioSession;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import android.net.Uri;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.database.RigNameList;
import radio.yl3ask.ft8yl.databinding.FragmentConfigBinding;
import radio.yl3ask.ft8yl.log.ThirdPartyService;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.rigs.NetworkRoute;



import android.content.Context; // BV6LC
import android.location.Location; // BV6LC
import android.location.LocationListener; // BV6LC
import java.text.SimpleDateFormat; // BV6LC
import java.util.TimeZone; // BV6LC
import java.util.Date; // BV6LC

import android.util.Log;

import radio.yl3ask.ft8yl.Ft8DecodedMessage;


import androidx.appcompat.app.AppCompatDelegate;

import android.content.SharedPreferences;


import com.getkeepsafe.taptargetview.TapTarget;
import com.getkeepsafe.taptargetview.TapTargetView;

/**
 * A simple {@link Fragment} subclass.
 * create an instance of this fragment.
 */
public class ConfigFragment extends Fragment implements radio.yl3ask.ft8yl.digibrig.DigibrigPairingDialog.Listener {
    private static final String TAG = "ConfigFragment";
    private MainViewModel mainViewModel;
    private FragmentConfigBinding binding;
    private com.google.android.material.button.MaterialButton digibrigRadioButton;
    private IntChoiceAdapter bauRateSpinnerAdapter;
    private IntChoiceAdapter dataBitsSpinnerAdapter;
    private IntChoiceAdapter parityBitsSpinnerAdapter;
    private IntChoiceAdapter stopBitsSpinnerAdapter;
	private IntChoiceAdapter gpsSpinnerAdapter;
	        
	
    private RigNameSpinnerAdapter rigNameSpinnerAdapter;
	
	
	private boolean isUiReady = false;
	

    public ConfigFragment() {
        // Required empty public constructor
    }
	
    @Override
    public void onResume() {
        super.onResume();
        if (binding != null) binding.keepOvernightSwitch.setChecked(mainViewModel.keepListeningOvernight());
    }
	
	@Override
    public void onPause() {
        super.onPause();
    }


    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
		mainViewModel = RadioSession.host(this);
    }

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		
		isUiReady = true;
		
		// Observe MainViewModel getUtcOffsetUpdate
		MainViewModel viewModel = RadioSession.host(this);
		viewModel.getUtcOffsetUpdate().observe(getViewLifecycleOwner(), new Observer<Long>() {
			@Override
			public void onChanged(Long offset) {
				// Reset the Spinner when the ViewModel reports an offset change
				//
			}
	
		});
		

				// Observe Connect Mode changes
				
				// Watch USB device changes

				// Optional: pull once up front in case the observer has not fired yet
				
			}


		//My grid locator
		private final TextWatcher onGridEditorChanged = new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void afterTextChanged(Editable editable) {
				if (!isUiReady || 
					mainViewModel == null ||
					mainViewModel.ft8TransmitSignal == null) {
					return; // short-term guard: avoid NPE while restoring view state
				}
				
				StringBuilder s=new StringBuilder();
				for (int j = 0; j < binding.inputMyGridEdit.getText().length(); j++) {
					if (j < 2) {
						s.append(Character.toUpperCase(binding.inputMyGridEdit.getText().charAt(j)));
					} else {
						s.append(Character.toLowerCase(binding.inputMyGridEdit.getText().charAt(j)));
					}
				}
				settings().setMyMaidenheadGrid(s.toString());
			}
		};

		//My callsign
		private final TextWatcher onMyCallEditorChanged = new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void afterTextChanged(Editable editable) {
				String callsign = editable.toString().toUpperCase().trim();
				if (callsign.length() > 0) {
					
					int[] hashes = Ft8DecodedMessage.computeHashes(callsign);
					Ft8Message.hashList.addHash(hashes[0], callsign); // h22
					Ft8Message.hashList.addHash(hashes[1], callsign); // h12
					Ft8Message.hashList.addHash(hashes[2], callsign); // h10
					
				}
				settings().setMyCallsign(callsign);
			}
		};

		// Wavelog: server URL, API key (stored encrypted, like the QRZ key) and station profile ID.
		private final TextWatcher onWavelogUrlChanged = afterTextChanged(text -> {
			settings().setWavelogUrl(text);
		});
		private final TextWatcher onWavelogApiKeyChanged = afterTextChanged(text -> {
			settings().setWavelogApiKey(text);
		});
		private final TextWatcher onWavelogStationIdChanged = afterTextChanged(text -> {
			settings().setWavelogStationId(text);
		});

		private static TextWatcher afterTextChanged(java.util.function.Consumer<String> onChange) {
			return new TextWatcher() {
				@Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
				@Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
				@Override public void afterTextChanged(Editable editable) { onChange.accept(editable.toString()); }
			};
		}

		private final TextWatcher onQrzApiKeyChanged=new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void afterTextChanged(Editable editable) {
				settings().setQrzApiKey(editable.toString());
							
			}
		};
	
		//Antenna
		private final TextWatcher onAntennaEditorChanged = new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void afterTextChanged(Editable editable) {
				settings().setAntenna(editable.toString().toUpperCase().trim());
			}
		};


		//Modifier
		private final TextWatcher onModifierEditorChanged = new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void afterTextChanged(Editable editable) {
				if (editable.toString().toUpperCase().trim().matches("[0-9]{3}|[A-Z]{1,4}")
						||editable.toString().trim().length()==0){
					binding.modifierEdit.setTextColor(requireContext().getColor(R.color.text_view_color));
					settings().setToModifier(editable.toString().toUpperCase().trim());
				}else{
					binding.modifierEdit.setTextColor(requireContext().getColor(R.color.text_view_error_color));
				}
			}
		};

		//CI-V address
		private final TextWatcher onCIVAddressEditorChanged = new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

			}

			@Override
			public void afterTextChanged(Editable editable) {
				if (editable.toString().length() < 2) {
					return;
				}
				String s = "0x" + editable.toString();
				if (s.matches("\\b0[xX][0-9a-fA-F]+\\b")) {//hexadecimal
					String temp = editable.toString().substring(0, 2).toUpperCase();
					int value = Integer.parseInt(temp, 16);
					if (value != preferences().civAddress) settings().setCivAddress(value);
					mainViewModel.setCivAddress();
				}
			}
		};

    @SuppressLint("SetTextI18n")
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
		
        binding = FragmentConfigBinding.inflate(inflater, container, false);


        //Time offset

        //Baud rate list
        setBauRateSpinner();

        //Data bits list
        setDataBitsSpinner();

        //Parity
        setParityBitsSpinner();

        //Stop bits
        setStopBitsSpinner();
		
		//GPS precision
        setGpsSpinner();
		
		// QRZ upload option

        //Radio model and parameter list
        setRigNameSpinner();


        //Audio output bit depth
        setAudioOutputBitsMode();

        // Audio output sample rate
        setAudioOutputRateMode();

        setDistanceUnit();
        binding.vibrate73Switch.setChecked(preferences().vibrateOn73);
        binding.vibrate73Switch.setOnCheckedChangeListener((button, checked) -> {
            settings().setVibrateOn73(checked);
        });
		
		// Theme
        setDarkMode();

        // Control mode: VOX, CAT
        setControlMode();

        //Connection type
        setConnectMode();
        mainViewModel.mutableIsFlexRadio.observe(getViewLifecycleOwner(), flex ->
                binding.flexRadioButton.setVisibility(Boolean.TRUE.equals(flex) ? View.VISIBLE : View.GONE));
        binding.flexRadioButton.setOnClickListener(view ->
                androidx.navigation.fragment.NavHostFragment.findNavController(this).navigate(R.id.flexRadioInfoFragment));


        //Help dialogs
        bindActions();


        //OnItemSelected handlers for the spinners
        setSpinnerOnItemSelected();

        SettingsSections.bind(binding, savedInstanceState);
        binding.digibrigRateGroup.check(mainViewModel.digitalReceiveRate() == 48000
                ? R.id.digibrigRate48 : R.id.digibrigRate12);
        binding.digibrigRateGroup.addOnButtonCheckedListener((group, id, checked) -> {
            if (checked && (id == R.id.digibrigRate12 || id == R.id.digibrigRate48))
                mainViewModel.setDigitalReceiveRate(id == R.id.digibrigRate48 ? 48000 : 12000);
        });
        binding.keepOvernightSwitch.setChecked(mainViewModel.keepListeningOvernight());
        binding.keepOvernightSwitch.setOnCheckedChangeListener((button, checked) ->
                mainViewModel.setKeepListeningOvernight(checked));
        binding.autoAfNoiseFloorSwitch.setChecked(preferences().autoAfNoiseFloor);
        binding.autoAfNoiseFloorSwitch.setOnCheckedChangeListener((button, checked) ->
                settings().setAutoAfNoiseFloor(checked));
        binding.keepSpotsSwitch.setChecked(preferences().keepSpots);
        binding.keepSpotsSwitch.setOnCheckedChangeListener((button, checked) -> settings().setKeepSpots(checked));
        binding.keepScreenOnSwitch.setChecked(ScreenAwake.enabled(requireContext()));
        binding.keepScreenOnSwitch.setOnCheckedChangeListener((button, checked) ->
                ScreenAwake.set(requireActivity(), checked));

        //FAQ button onClick
        binding.faqButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
				
				Intent intent=new Intent();
				intent.setAction(Intent.ACTION_VIEW);
				Uri uri=Uri.parse("https://github.com/skakri/FT8YL/tree/main/docs");
				intent.setData(uri);
				requireContext().startActivity(intent);

            }
        });

        //Maidenhead grid
        binding.inputMyGridEdit.removeTextChangedListener(onGridEditorChanged);
        binding.inputMyGridEdit.setText(preferences().myMaidenheadGrid);
        binding.inputMyGridEdit.addTextChangedListener(onGridEditorChanged);

        //My callsign
        binding.inputMycallEdit.removeTextChangedListener(onMyCallEditorChanged);
        binding.inputMycallEdit.setText(preferences().myCallsign);
        binding.inputMycallEdit.addTextChangedListener(onMyCallEditorChanged);
		
		String callsign = binding.inputMycallEdit.getText().toString().trim();
		if (callsign.isEmpty()) {
			TapTargetView.showFor(requireActivity(),
				TapTarget.forView(binding.inputMycallEdit, GeneralVariables.getStringFromResource(R.string.set_you_callsign), GeneralVariables.getStringFromResource(R.string.set_you_callsign_in_field))
					.outerCircleColor(R.color.m3_primary)
					.targetCircleColor(R.color.m3_on_primary)
					.titleTextSize(20)
					.descriptionTextSize(14)
					.outerCircleAlpha(0.96f)
					.titleTextColor(R.color.m3_on_primary)
					.descriptionTextColor(R.color.m3_on_primary)
					.cancelable(true),
				new TapTargetView.Listener() {
					@Override
					public void onTargetDismissed(TapTargetView view, boolean userInitiated) {
						super.onTargetDismissed(view, userInitiated);
					}
				});
		}		

        //Modifier
        binding.modifierEdit.removeTextChangedListener(onModifierEditorChanged);
        binding.modifierEdit.setText(preferences().toModifier);
        binding.modifierEdit.addTextChangedListener(onModifierEditorChanged);


        //CI-V address
        binding.civAddressEdit.removeTextChangedListener(onCIVAddressEditorChanged);
        binding.civAddressEdit.setText(GeneralVariables.getCivAddressStr());
        binding.civAddressEdit.addTextChangedListener(onCIVAddressEditorChanged);

        // Wavelog
        radio.yl3ask.ft8yl.settings.Settings logSettings = preferences();
        binding.wavelogUrlEdit.removeTextChangedListener(onWavelogUrlChanged);
        binding.wavelogUrlEdit.setText(logSettings.wavelogUrl);
        binding.wavelogUrlEdit.addTextChangedListener(onWavelogUrlChanged);
        binding.wavelogApiKeyEdit.removeTextChangedListener(onWavelogApiKeyChanged);
        binding.wavelogApiKeyEdit.setText(logSettings.wavelogApiKey);
        binding.wavelogApiKeyEdit.addTextChangedListener(onWavelogApiKeyChanged);
        binding.wavelogStationIdEdit.removeTextChangedListener(onWavelogStationIdChanged);
        binding.wavelogStationIdEdit.setText(logSettings.wavelogStationId);
        binding.wavelogStationIdEdit.addTextChangedListener(onWavelogStationIdChanged);

		
        // QRZ settings
        binding.qrzApiKeyTextEdit.removeTextChangedListener(onQrzApiKeyChanged);
        binding.qrzApiKeyTextEdit.setText(logSettings.qrzApiKey);
        binding.qrzApiKeyTextEdit.addTextChangedListener(onQrzApiKeyChanged);
		
		//PSK Report
		//Save PSK Report option
        binding.pskReportSwitch.setOnCheckedChangeListener(null);
        binding.pskReportSwitch.setChecked(logSettings.pskReporter);

        binding.pskReportSwitch.setOnCheckedChangeListener(
                (button, enabled) -> mainViewModel.setPskReporting(enabled));
        //PSK help
		
        binding.pskspotImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                new HelpDialog(requireContext(), requireActivity()
                        , GeneralVariables.getStringFromResource(R.string.psk_help)
                        , true).show();
            }
        });

		//My antenna
        binding.inputAntennaEdit.removeTextChangedListener(onAntennaEditorChanged);
        binding.inputAntennaEdit.setText(preferences().antenna);
        binding.inputAntennaEdit.addTextChangedListener(onAntennaEditorChanged);

		// SWR/ALC Alert
		binding.swrAlcAlertSwitch.setOnCheckedChangeListener(null);
        binding.swrAlcAlertSwitch.setChecked(preferences().swrAlcAlert); // SWR/Alc

		
        binding.swrAlcAlertSwitch.setOnCheckedChangeListener((button, checked) ->
                settings().setSwrAlcAlert(checked));

        //Radio model
        binding.rigNameSpinner.setSelection(preferences().modelNo);

	
		// Get the RigName object for this option
		
		
        //Serial data bits
        binding.dataBitsSpinner.setSelection(dataBitsSpinnerAdapter.getPosition(preferences().serialDataBits));
        //Serial stop bits
        binding.stopBitsSpinner.setSelection(stopBitsSpinnerAdapter.getPosition(preferences().serialStopBits));
        binding.parityBitsSpinner.setSelection(parityBitsSpinnerAdapter.getPosition(preferences().serialParity));
        //Baud rate
        binding.baudRateSpinner.setSelection(bauRateSpinnerAdapter.getPosition(
                preferences().baudRate));

        binding.enableWavelogSwitch.setOnCheckedChangeListener(null);
        binding.enableWavelogSwitch.setChecked(logSettings.wavelog);
        binding.enableWavelogSwitch.setOnCheckedChangeListener((button, checked) -> settings().setWavelog(checked));
        radio.yl3ask.ft8yl.log.UploadQueue.mutablePending.observe(getViewLifecycleOwner(), pending -> {
            if (binding != null) binding.uploadPendingText.setText(getString(R.string.upload_pending, pending));
        });
        binding.uploadNowButton.setOnClickListener(v -> radio.yl3ask.ft8yl.log.UploadQueue.retryNow());
        binding.testWavelogButton.setOnClickListener(v -> {
            binding.testWavelogButton.setEnabled(false);
            binding.testWavelogButton.setText(R.string.testing);
            new Thread(() -> {
                String problem = ThirdPartyService.checkWavelogConnection();
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (binding == null || !isAdded()) return;
                    binding.testWavelogButton.setEnabled(true);
                    binding.testWavelogButton.setText(problem == null ? R.string.pass : R.string.fail);
                    if (problem != null) ToastMessage.show("Wavelog: " + problem);
                    else radio.yl3ask.ft8yl.log.UploadQueue.retryNow(); // send what was held back
                });
            }, "wavelog-test").start();
        });
        //Save to QRZ option
		
        binding.enableQrzSwitch.setOnCheckedChangeListener(null);
        binding.enableQrzSwitch.setChecked(logSettings.qrz);
        binding.enableQrzSwitch.setOnCheckedChangeListener((button, checked) -> settings().setQrz(checked));

        //Save SWL option
        binding.saveSWLSwitch.setOnCheckedChangeListener(null);
        binding.saveSWLSwitch.setChecked(logSettings.saveDecodes);
        binding.saveSWLSwitch.setOnCheckedChangeListener((button, checked) -> settings().setSaveDecodes(checked));

        //Save SWL option
        binding.saveSWLQSOSwitch.setOnCheckedChangeListener(null);
        binding.saveSWLQSOSwitch.setChecked(logSettings.saveSwlQsos);
        binding.saveSWLQSOSwitch.setOnCheckedChangeListener((button, checked) -> settings().setSaveSwlQsos(checked));


        //Get the Maidenhead grid
        binding.configGetGridImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                String grid = MaidenheadGrid.getMyMaidenheadGrid(getContext(), (preferences().gpsPrecision*2+4));
				
				if (!grid.equals("")) {
					ToastMessage.show(String.format("Get Grid from GPS:%s",grid));
                    binding.inputMyGridEdit.setText(grid);
                }
				else{
					ToastMessage.show(String.format("GPS not enabled? %s",grid));
				}
			}
        });

        //Serial defaults reset button
        binding.serialDefaultButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                settings().resetSerialFormat();
                requireActivity().runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        binding.parityBitsSpinner.setSelection(
                                parityBitsSpinnerAdapter.getPosition(preferences().serialParity));
                        binding.dataBitsSpinner.setSelection(
                                dataBitsSpinnerAdapter.getPosition(preferences().serialDataBits));
                        binding.stopBitsSpinner.setSelection(
                                stopBitsSpinnerAdapter.getPosition(preferences().serialStopBits));
                    }
                });

            }
        });


        return binding.getRoot();
    }

    /**
     * Set the spinners' OnItemSelected handlers; avoids rewriting config to the database when entering the main screen
     */
    private void setSpinnerOnItemSelected(){

			View root = binding.getRoot();
			root.post(() -> {
				// binding is nulled once the Fragment view is destroyed; check first
				if (binding == null) return;

					// Select radio
					binding.rigNameSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
						@Override
						public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
                            if (i == preferences().modelNo) return;
                            RigNameList.RigName rig = rigNameSpinnerAdapter.getRigName(i);
                            settings().selectRig(i, rigNameSpinnerAdapter.getRigDesc(i),
                                    rig.instructionSet, rig.address, rig.bauRate);
                            setAddrAndBauRate(rig);
                        }

						@Override
						public void onNothingSelected(AdapterView<?> adapterView) {
						}
					});


					binding.baudRateSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
						@Override
						public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
							int value = bauRateSpinnerAdapter.getValue(i);
							if (value != preferences().baudRate) settings().setBaudRate(value);
						}

						@Override
						public void onNothingSelected(AdapterView<?> adapterView) {
						}
					});

					//Serial data bits
					binding.dataBitsSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
						@Override
						public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
							int value = dataBitsSpinnerAdapter.getValue(i);
							if (value != preferences().serialDataBits) settings().setSerialDataBits(value);
						}

						@Override
						public void onNothingSelected(AdapterView<?> adapterView) {

						}
					});

					//Serial stop bits
					binding.stopBitsSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
						@Override
						public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
							int value = stopBitsSpinnerAdapter.getValue(i);
							if (value != preferences().serialStopBits) settings().setSerialStopBits(value);
						}

						@Override
						public void onNothingSelected(AdapterView<?> adapterView) {

						}
					});

					//Parity
					binding.parityBitsSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
						@Override
						public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
							int value = parityBitsSpinnerAdapter.getValue(i);
							if (value != preferences().serialParity) settings().setSerialParity(value);
						}

						@Override
						public void onNothingSelected(AdapterView<?> adapterView) {

						}
					});
			});

    }

    /**
     * Set address, baud rate and instruction set
     *
     * @param rigName radio model
     */
    private void setAddrAndBauRate(RigNameList.RigName rigName) {
        mainViewModel.setCivAddress();
        binding.civAddressEdit.setText(String.format("%X", rigName.address));
        binding.baudRateSpinner.setSelection(
                bauRateSpinnerAdapter.getPosition(rigName.bauRate));
    }


	/**
	 * A logbook's bulk upload: a period spinner (today, this month, this year, all) and a button
	 * that queues those logged QSOs. The upload queue skips QSOs already confirmed and treats
	 * ones the logbook already has as done, so it is safe to press again.
	 */
	private void bindBulkUpload(Button button, Spinner period, String service,
			java.util.function.IntSupplier saved, java.util.function.IntConsumer save) {
		period.setAdapter(IntChoiceAdapter.labels("Today", "ThisMonth", "ThisYear", "All"));
		period.setSelection(saved.getAsInt());
		period.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
			@Override
			public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
				if (position == saved.getAsInt()) return;
				save.accept(position);
			}

			@Override
			public void onNothingSelected(AdapterView<?> parent) { }
		});
		button.setOnClickListener(v -> {
			button.setEnabled(false);
			int option = saved.getAsInt();
			new Thread(() -> {
				int queued = new ThirdPartyService(mainViewModel).queueLoggedQsos(service, option);
				new Handler(Looper.getMainLooper()).post(() -> {
					if (binding == null || !isAdded()) return;
					button.setEnabled(true);
					ToastMessage.show(queued < 0 ? getString(R.string.upload_log_unreadable)
							: getString(R.string.upload_queued, queued));
				});
			}, "bulk-upload").start();
		});
	}
    /**
     * Set GPS precision
     */
    private void setGpsSpinner(){
		
        gpsSpinnerAdapter = IntChoiceAdapter.labels("Low", "Medium", "High", "Ultra High");
		
		
        binding.precisionSpinner.setAdapter(gpsSpinnerAdapter);
		

		// OnItemSelectedListener saves the selected value
		binding.precisionSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
			@Override
			public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position == preferences().gpsPrecision) return;
                settings().setGpsPrecision(position);
                String grid = MaidenheadGrid.getMyMaidenheadGrid(getContext(), position * 2 + 4);
                binding.inputMyGridEdit.setText(grid.isEmpty() ? preferences().displayGrid() : grid);
			}

			@Override
			public void onNothingSelected(AdapterView<?> parent) {
				// Default option, low precision
				settings().setGpsPrecision(0);
			}
		});

		// Select based on the saved setting
		int savedPrecision = preferences().gpsPrecision; // saved setting
		binding.precisionSpinner.setSelection(savedPrecision);

    }


    /**
     * Set up the baud rate list
     */
    private void setBauRateSpinner() {
        bauRateSpinnerAdapter = IntChoiceAdapter.baudRates();
        binding.baudRateSpinner.setAdapter(bauRateSpinnerAdapter);
    }

    /**
     * Set up the data bits list
     */
    private void setDataBitsSpinner(){
        dataBitsSpinnerAdapter = IntChoiceAdapter.dataBits();
        binding.dataBitsSpinner.setAdapter(dataBitsSpinnerAdapter);
    }

    /**
     * Set up the parity list
     */
    private void setParityBitsSpinner(){
        parityBitsSpinnerAdapter = IntChoiceAdapter.parity(requireContext());
        binding.parityBitsSpinner.setAdapter(parityBitsSpinnerAdapter);
    }
    /**
     * Set up the stop bits list
     */
    private void setStopBitsSpinner(){
        stopBitsSpinnerAdapter = IntChoiceAdapter.stopBits();
        binding.stopBitsSpinner.setAdapter(stopBitsSpinnerAdapter);
    }

    /**
     * Set up the radio model and parameter list
     */
    private void setRigNameSpinner() {
        setupHamlibModelSpinner();
        rigNameSpinnerAdapter = new RigNameSpinnerAdapter(requireContext());
        binding.rigNameSpinner.setAdapter(rigNameSpinnerAdapter);

    }

    private java.util.List<HamlibModels.Model> hamlibModels;

    private void setupHamlibModelSpinner() {
        hamlibModels = HamlibModels.list();
        java.util.List<HamlibModels.Model> models = hamlibModels;
        java.util.ArrayList<String> labels = new java.util.ArrayList<>();
        labels.add("Select a Hamlib radio");
        for (HamlibModels.Model model : models) labels.add(model.toString());
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_dropdown_item, labels);
        binding.hamlibModelSpinner.setAdapter(adapter);

        HamlibModels.Model selected = HamlibModels.resolve(
                models, preferences().hamlibModel);
        binding.hamlibModelSpinner.setSelection(selected == null ? 0 : models.indexOf(selected) + 1);
        binding.g90AccCompatibility.setChecked(preferences().g90Acc);
        binding.g90AccCompatibility.setOnCheckedChangeListener((button, checked) -> {
            if (preferences().g90Acc == checked) return;
            settings().setG90Acc(checked);
            mainViewModel.onG90CompatibilityChanged();
        });
        binding.hamlibModelSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                int next = position > 0 && position <= models.size() ? models.get(position - 1).id : 0;
                HamlibModels.Model current = HamlibModels.resolve(
                        models, preferences().hamlibModel);
                int currentId = current == null ? 0 : current.id;
                if (next == currentId) {
                    updateHamlibModelVisibility();
                    return;
                }
                if (mainViewModel != null && mainViewModel.isRigConnected()) {
                    if (mainViewModel.ft8TransmitSignal != null && mainViewModel.ft8TransmitSignal.isTransmitting()) {
                        ToastMessage.show("Stop transmission before changing the radio model");
                        binding.hamlibModelSpinner.setSelection(current == null ? 0 : models.indexOf(current) + 1);
                        return;
                    }
                    if (mainViewModel.ft8TransmitSignal != null) mainViewModel.ft8TransmitSignal.setActivated(false);
                    mainViewModel.disconnectRig();
                }
                settings().setHamlibModel(next);
                updateHamlibModelVisibility();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
    }

    private void updateHamlibModelVisibility() {
        boolean hamlib = preferences().connectMode != ConnectMode.NETWORK;
        binding.hamlibModelSpinner.setVisibility(hamlib ? View.VISIBLE : View.INVISIBLE);
        binding.rigNameSpinner.setVisibility(hamlib ? View.INVISIBLE : View.VISIBLE);
        int index = binding.hamlibModelSpinner.getSelectedItemPosition() - 1;
        boolean g90 = hamlib && index >= 0 && index < hamlibModels.size() && hamlibModels.get(index).isG90();
        binding.g90AccCompatibility.setVisibility(g90 ? View.VISIBLE : View.GONE);
    }


    /**
     * Set audio output bit depth
     */
    private void setAudioOutputBitsMode() {
        binding.audioBitsRadioGroup.clearChecked();
        binding.audio32BitsRadioButton.setChecked(preferences().audioOutput32Bit);
        binding.audio16BitsRadioButton.setChecked(!preferences().audioOutput32Bit);


        binding.audio32BitsRadioButton.setEnabled(false);
        binding.audio16BitsRadioButton.setEnabled(false);

    }

    /**
     * Output audio sample rate setting
     */
    private void setAudioOutputRateMode() {
        binding.audioRateRadioGroup.clearChecked();
        binding.audio12kRadioButton.setChecked(preferences().audioSampleRate==12000);
        binding.audio24kRadioButton.setChecked(preferences().audioSampleRate==24000);
        binding.audio48kRadioButton.setChecked(preferences().audioSampleRate==48000);

        View.OnClickListener listener = new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (binding.audio12kRadioButton.isChecked()) settings().setAudioSampleRate(12000);
                if (binding.audio24kRadioButton.isChecked()) settings().setAudioSampleRate(24000);
                if (binding.audio48kRadioButton.isChecked()) settings().setAudioSampleRate(48000);
            }
        };

        binding.audio12kRadioButton.setOnClickListener(listener);
        binding.audio24kRadioButton.setOnClickListener(listener);
        binding.audio48kRadioButton.setOnClickListener(listener);

    }

    /**
     * Message list display mode
     */
    /** Distance unit for decode and log lists; kilometres by default. */
    private void setDistanceUnit() {
        binding.distanceUnitRadioGroup.clearChecked();
        (preferences().useMiles ? binding.distanceMilesRadioButton : binding.distanceKmRadioButton).setChecked(true);
        View.OnClickListener listener = view -> {
            settings().setUseMiles(view == binding.distanceMilesRadioButton);
        };
        binding.distanceKmRadioButton.setOnClickListener(listener);
        binding.distanceMilesRadioButton.setOnClickListener(listener);
    }

	/**
     * Set dark mode
     */
    private void setDarkMode() {
        
		// Initialize the RadioButtons (without triggering the listener)
		binding.darkModeRadioGroup.clearOnButtonCheckedListeners();
		 
		switch (GeneralVariables.darkModeSetting) {
			case 1: // force light
				binding.darkMode1RadioButton.setChecked(true);
				break;
			case 2: // force dark
				binding.darkMode2RadioButton.setChecked(true);
				break;
			default: // follow system
				binding.darkMode0RadioButton.setChecked(true);
				break;
		}
		
		binding.darkModeRadioGroup.addOnButtonCheckedListener((group, checkedId, checked) -> {
			if (!checked) return;
			int newMode = 0;
			if (checkedId == R.id.darkMode0RadioButton) {
				newMode = 0;
			} else if (checkedId == R.id.darkMode1RadioButton) {
				newMode = 1;
			} else if (checkedId == R.id.darkMode2RadioButton) {
				newMode = 2;
			}
			
			

			if (GeneralVariables.darkModeSetting == newMode) return;
			
			if (GeneralVariables.darkModeSetting != newMode) {
				GeneralVariables.darkModeSetting = newMode;
				SharedPreferences prefs = requireContext().getSharedPreferences("ft8tw_config", Context.MODE_PRIVATE);
				prefs.edit().putInt("darkMode", newMode).apply();

				switch (newMode) {
					case 0:
						AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
						break;
					case 1:
						AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
						break;
					case 2:
						AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
						break;
				}
			}

		});


    }

    /**
     * Set control mode: VOX, CAT
     */
    private void setControlMode() {
        binding.controlModeRadioGroup.clearChecked();

        switch (preferences().controlMode) {
            case ControlMode.CAT:
            case ConnectMode.NETWORK:
                binding.ctrCATradioButton.setChecked(true);
                break;
            case ControlMode.RTS:
                binding.ctrRTSradioButton.setChecked(true);
                break;
            case ControlMode.DTR:
                binding.ctrDTRradioButton.setChecked(true);
                break;
            default:
                binding.ctrVOXradioButton.setChecked(true);
        }

		
        View.OnClickListener listener = new View.OnClickListener() {
            @Override
            public void onClick(View view) { // VOX/CAT/RTS/DTR option pressed
                int buttonId = binding.controlModeRadioGroup.getCheckedButtonId();
                if (buttonId == binding.ctrVOXradioButton.getId()) {
                    settings().setControlMode(ControlMode.VOX);
                } else if (buttonId == binding.ctrCATradioButton.getId()) {//CAT mode
                    settings().setControlMode(ControlMode.CAT);
					
					//neralVariables.hasShownUsbSelectDialog = false; // selecting CAT lets the user choose
					mainViewModel.getUsbDevice(); // trigger device selection
                } else if (buttonId == binding.ctrRTSradioButton.getId()) {//RTS mode
                    settings().setControlMode(ControlMode.RTS);
                } else if (buttonId == binding.ctrDTRradioButton.getId()) {//DTR mode
                    settings().setControlMode(ControlMode.DTR);
                }
                mainViewModel.setControlMode();//notify the radio control mode change
				
                //CI-V commands still work with both CAT and RTS; both use the serial port
                if (preferences().controlMode == ControlMode.CAT
                        || preferences().controlMode == ControlMode.RTS
                        || preferences().controlMode == ControlMode.DTR) {
                    if (!mainViewModel.isRigConnected()) {
						//GeneralVariables.hasShownUsbSelectDialog = false; // let the user choose
                        mainViewModel.getUsbDevice();
                    } else {
                        mainViewModel.setOperationBand();
                    }
                }
				/* Save Control Mode */
                setConnectMode();
            }
        };

        binding.ctrCATradioButton.setOnClickListener(listener);
        binding.ctrVOXradioButton.setOnClickListener(listener);
        binding.ctrRTSradioButton.setOnClickListener(listener);
        binding.ctrDTRradioButton.setOnClickListener(listener);
    }

    /**
     * Set the connection type: USB or BLUE_TOOTH
     */
    @Override public void onDigibrigPairing(String address,
            radio.yl3ask.ft8yl.digibrig.PairingMaterial pairing, int modelId) {
        settings().setHamlibModel(modelId);
        HamlibModels.Model selected = HamlibModels.byId(hamlibModels, modelId);
        binding.hamlibModelSpinner.setSelection(hamlibModels.indexOf(selected) + 1);
        binding.g90AccCompatibility.setChecked(preferences().g90Acc);
        mainViewModel.connectDigibrig(address, pairing);
        setConnectMode();
    }

    @Override public void onDigibrigPairingCancelled() {
        if (binding != null) setConnectMode();
    }

    private void setConnectMode() {
        updateHamlibModelVisibility();
        if (digibrigRadioButton == null) {
            digibrigRadioButton = (com.google.android.material.button.MaterialButton) getLayoutInflater()
                    .inflate(R.layout.settings_segment, binding.connectModeRadioGroup, false);
            digibrigRadioButton.setId(View.generateViewId());
            digibrigRadioButton.setText("Digibrig");

            binding.connectModeRadioGroup.addView(digibrigRadioButton);
        }
        if (preferences().controlMode == ControlMode.CAT) {
            binding.connectModeLayout.setVisibility(View.VISIBLE);
            binding.serialLayout.setVisibility(View.VISIBLE);
        } else {
            binding.connectModeLayout.setVisibility(View.GONE);
            binding.serialLayout.setVisibility(View.GONE);
        }
        binding.connectModeRadioGroup.clearChecked();
        switch (preferences().connectMode) {
            case ConnectMode.USB_CABLE:
                binding.cableConnectRadioButton.setChecked(true);
                break;
            case ConnectMode.BLUE_TOOTH:
                binding.bluetoothConnectRadioButton.setChecked(true);
                break;
            case ConnectMode.NETWORK:
                binding.networkConnectRadioButton.setChecked(true);
                break;
            case ConnectMode.DIGIBRIG:
                digibrigRadioButton.setChecked(true);
                break;
        }
        View.OnClickListener listener = new View.OnClickListener() {
            @Override
            public void onClick(View view) { // CABLE/BLUETOOTH/NETWORK option pressed
                int buttonId = binding.connectModeRadioGroup.getCheckedButtonId();
                int previousMode = preferences().connectMode;
                if (buttonId == digibrigRadioButton.getId()) {
                    new radio.yl3ask.ft8yl.digibrig.DigibrigPairingDialog()
                            .show(getChildFragmentManager(), "digibrig-pairing");
                    return;
                }
                if (buttonId == binding.cableConnectRadioButton.getId()) {
                    settings().setConnectMode(ConnectMode.USB_CABLE);
					
					//neralVariables.hasShownUsbSelectDialog = false;  // let the user choose USB
					//inViewModel.getUsbDevice(); // trigger device selection
					
                } else if (buttonId == binding.bluetoothConnectRadioButton.getId()) {
                    settings().setConnectMode(ConnectMode.BLUE_TOOTH);
                }else if (buttonId==binding.networkConnectRadioButton.getId()){
                    settings().setConnectMode(ConnectMode.NETWORK);
                }
				
                if (previousMode == ConnectMode.DIGIBRIG
                        && preferences().connectMode != ConnectMode.DIGIBRIG
                        && mainViewModel != null) mainViewModel.disconnectRig();

                updateHamlibModelVisibility();
				/* Save Connect Mode */
				
				
				// BV6LC trigger USB check
				if (mainViewModel == null) {
					Log.e("DEBUG", "mainViewModel is NULL! Cannot proceed setConnectMode");
					// Could return here to stop
					return;
				}
				
				
				if (preferences().connectMode == ConnectMode.USB_CABLE) {
					if (!mainViewModel.isRigConnected()) {
						mainViewModel.getUsbDevice();
					} else {
						mainViewModel.setOperationBand();
					}
				}

                //------Show the Bluetooth list, select, then connect
                if (preferences().connectMode == ConnectMode.BLUE_TOOTH) {
                    //Android 12+ requires a Bluetooth permission check:
                    new SelectBluetoothDialog(
							requireContext(),
							mainViewModel ,
							new SelectBluetoothDialog.OnBluetoothSelectedListener() {
								@Override
								public void onBluetoothSelected(String selectedDevice) {
								// Save the selected Bluetooth device string
								settings().setBtName(selectedDevice);
								}
							}
					).show();
                }
				else
				{
				}

                if (preferences().connectMode == ConnectMode.NETWORK) {
                    NetworkRoute route = NetworkRoute.forProfile(preferences().connectMode,
                            preferences().instructionSet);
                    switch (route) {
                        case FLEX:
                            new SelectFlexRadioDialog(requireContext(), mainViewModel).show();
                            break;
                        case ICOM:
                        case XIEGU:
                            new LoginIcomRadioDialog(requireContext(), route,
                                    mainViewModel::connectWifiRig).show();
                            break;
                        case UNAVAILABLE:
                            ToastMessage.show(getString(R.string.network_model_unavailable));
                            break;
                    }
                }
            }
        };
        binding.cableConnectRadioButton.setOnClickListener(listener);
        binding.bluetoothConnectRadioButton.setOnClickListener(listener);
        binding.networkConnectRadioButton.setOnClickListener(listener);
        digibrigRadioButton.setOnClickListener(listener);

        //Cloudlog help
        //QRZ help
		
        binding.qrzSettingsImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                new HelpDialog(requireContext(), requireActivity()
                        , GeneralVariables.getStringFromResource(R.string.qrz_help)
                        , true).show();
            }
        });

    }


    /**
     * Write a config value to the database
     *
     * @param KeyName key
     * @param Value   value
     */

    private void bindActions() {
        SettingsHelp.bind(requireActivity(), binding);
        binding.debugButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
				
				String filePath = requireContext().getFilesDir() + "/ft8tw_log.txt";
				// Start ErrorActivity with the file path
				Intent intent = new Intent(requireContext(), ErrorActivity.class);
				intent.putExtra("error_title", requireContext().getString(R.string.error_title));
				intent.putExtra("error_log_path", filePath);  // pass the path only
				intent.putExtra("debug", "1");
				intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
				requireContext().startActivity(intent);

            }
        });

        // QRZ TEST
        binding.testQrzButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                binding.testQrzButton.setEnabled(false);
                binding.testQrzButton.setText(getResources().getString(R.string.testing));
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        boolean result = ThirdPartyService.CheckQRZConnection();
                        new Handler(Looper.getMainLooper()).post(new Runnable() {
                            @Override
                            public void run() {
                                if (binding == null || !isAdded()) return; // Settings may be closed by now
                                if (result) {
                                    binding.testQrzButton.setText(getResources().getString(R.string.pass));
                                } else {
                                    binding.testQrzButton.setText(getResources().getString(R.string.fail));
                                }
                                // Clear the text
                                new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (binding == null || !isAdded()) return; // Settings may be closed by now
                                        binding.testQrzButton.setEnabled(true);
                                        binding.testQrzButton.setText(getResources().getString(R.string.test));
                                    }
                                }, 3000);
                            }
                        });
                    }
                }).start();}
        });		

		bindBulkUpload(binding.UploadQrzButton, binding.UploadQrzOptSpinner, "qrz",
				() -> preferences().qrzUploadPeriod, settings()::setQrzUploadPeriod);
		bindBulkUpload(binding.uploadWavelogButton, binding.uploadWavelogOptSpinner, "wavelog",
				() -> preferences().wavelogUploadPeriod, settings()::setWavelogUploadPeriod);

        binding.clearFollowButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                new ClearCacheDataDialog(requireContext(), requireActivity()
                        ,mainViewModel.databaseOpr
                        ,ClearCacheDataDialog.CACHE_MODE.FOLLOW_DATA).show();
            }
        });
        binding.clearLogCacheButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                new ClearCacheDataDialog(requireContext(), requireActivity()
                        ,mainViewModel.databaseOpr
                        ,ClearCacheDataDialog.CACHE_MODE.SWL_MSG).show();
            }
        });
        binding.clearSWlQsoButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                new ClearCacheDataDialog(requireContext(), requireActivity()
                        ,mainViewModel.databaseOpr
                        ,ClearCacheDataDialog.CACHE_MODE.SWL_QSO).show();
            }
        });
		
		//Delete shared temp files
        binding.clearShareDataButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        GeneralVariables.clearCache(binding.getRoot().getContext());
                    }
                }).start();
            }
        });
		
		//Delete QSO count
        binding.clearQsoCntButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        GeneralVariables.qsoCnt=0;
						ToastMessage.show( GeneralVariables.getStringFromResource(R.string.config_clear_qso_cnt_cleared) ); 
						mainViewModel.databaseOpr.writeConfig("qsoCnt", "0", null);
                    }
                }).start();
            }
        });


        // Prefer GPS
		binding.synTImeButton.setOnClickListener(
			new View.OnClickListener()
			{
				@Override public void onClick(View view) {
					
					mainViewModel.syncTimeWithGpsOrNetwork(requireContext(), requireActivity() , 
						() -> ToastMessage.show(GeneralVariables.getStringFromResource(R.string.time_sync_ok)),
						errMsg -> ToastMessage.show(String.format(GeneralVariables.getStringFromResource(R.string.time_sync_fail_detail), errMsg))
					);
				}
			});


		}

    // Restore the top card, since labels and radio choices wrap differently after rotation.
    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        SettingsSections.save(binding, state);
    }

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		
		// 1) Unbind all Spinners from their adapters and null the adapter references
		
		binding.baudRateSpinner.setAdapter(null);
        bauRateSpinnerAdapter = null;

        binding.dataBitsSpinner.setAdapter(null);
        dataBitsSpinnerAdapter = null;

        binding.parityBitsSpinner.setAdapter(null);
        parityBitsSpinnerAdapter = null;

        binding.stopBitsSpinner.setAdapter(null);
        stopBitsSpinnerAdapter = null;

        binding.precisionSpinner.setOnItemSelectedListener(null);
        binding.precisionSpinner.setAdapter(null);
        gpsSpinnerAdapter = null;

        binding.UploadQrzOptSpinner.setOnItemSelectedListener(null);
        binding.UploadQrzOptSpinner.setAdapter(null);

        binding.rigNameSpinner.setAdapter(null);
        rigNameSpinnerAdapter = null;

        SettingsSections.detach(binding);
        digibrigRadioButton = null;
		binding = null; // release view memory to prevent leaks
	}

}


