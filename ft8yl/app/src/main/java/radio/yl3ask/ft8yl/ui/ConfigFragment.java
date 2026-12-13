package radio.yl3ask.ft8yl.ui;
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

import com.google.android.material.tabs.TabLayout;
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
import android.widget.CompoundButton;


import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;

import androidx.lifecycle.ViewModelProvider;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import android.net.Uri;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.EncryptionUtil;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.database.RigNameList;
import radio.yl3ask.ft8yl.databinding.FragmentConfigBinding;
import radio.yl3ask.ft8yl.log.ThirdPartyService;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.rigs.InstructionSet;
import radio.yl3ask.ft8yl.timer.UtcTimer;



import android.content.Context; // BV6LC
import android.location.Location; // BV6LC
import android.location.LocationListener; // BV6LC
import java.text.SimpleDateFormat; // BV6LC
import java.util.TimeZone; // BV6LC
import java.util.Date; // BV6LC

import android.util.Log;

import radio.yl3ask.ft8yl.Ft8DecodedMessage;
import radio.yl3ask.ft8yl.LogExt;


import android.widget.RadioButton;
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
    private RadioButton digibrigRadioButton;
    private BauRateSpinnerAdapter bauRateSpinnerAdapter;
    private SerialDataBitsSpinnerAdapter dataBitsSpinnerAdapter;
    private SerialParityBitsSpinnerAdapter parityBitsSpinnerAdapter;
    private SerialStopBitsSpinnerAdapter stopBitsSpinnerAdapter;
	private GpsSpinnerAdapter gpsSpinnerAdapter;
	        
	
    private RigNameSpinnerAdapter rigNameSpinnerAdapter;
	
	
	private boolean isUiReady = false;
	

    public ConfigFragment() {
        // Required empty public constructor
    }
	
    @Override
    public void onResume() {
        super.onResume();
    }
	
	@Override
    public void onPause() {
        super.onPause();
    }


    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
		mainViewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);
    }

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		
		isUiReady = true;
		
		// Observe MainViewModel getUtcOffsetUpdate
		MainViewModel viewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);
		viewModel.getUtcOffsetUpdate().observe(getViewLifecycleOwner(), new Observer<Long>() {
			@Override
			public void onChanged(Long offset) {
				// Reset the Spinner when the ViewModel reports an offset change
				//
				setUtcTimeOffsetSpinner();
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
				writeConfig("grid", s.toString());
				GeneralVariables.setMyMaidenheadGrid(s.toString());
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
				writeConfig("callsign", editable.toString().toUpperCase().trim());
				String callsign = editable.toString().toUpperCase().trim();
				if (callsign.length() > 0) {
					
					int[] hashes = Ft8DecodedMessage.computeHashes(callsign);
					Ft8Message.hashList.addHash(hashes[0], callsign); // h22
					Ft8Message.hashList.addHash(hashes[1], callsign); // h12
					Ft8Message.hashList.addHash(hashes[2], callsign); // h10
					
				}
				GeneralVariables.myCallsign = (editable.toString().toUpperCase().trim());
			}
		};

		// Wavelog: server URL, API key (stored encrypted, like the QRZ key) and station profile ID.
		private final TextWatcher onWavelogUrlChanged = afterTextChanged(text -> {
			GeneralVariables.wavelogUrl = text.trim();
			writeConfig("wavelogUrl", GeneralVariables.wavelogUrl);
		});
		private final TextWatcher onWavelogApiKeyChanged = afterTextChanged(text -> {
			GeneralVariables.wavelogApiKey = text.trim();
			try {
				writeConfig("wavelogApiKey", EncryptionUtil.encryptPassword(GeneralVariables.wavelogApiKey, requireContext()));
			} catch (Exception e) {
				LogExt.e(TAG, "Could not store the Wavelog API key: " + e.getMessage());
			}
		});
		private final TextWatcher onWavelogStationIdChanged = afterTextChanged(text -> {
			GeneralVariables.wavelogStationId = text.trim();
			writeConfig("wavelogStationId", GeneralVariables.wavelogStationId);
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
				GeneralVariables.qrzApiKey = editable.toString();
				
				
				try {
					
					String encryptedPassword = EncryptionUtil.encryptPassword(GeneralVariables.qrzApiKey, requireContext());
					writeConfig("qrzApiKey", encryptedPassword);
					
				} catch (Exception e) {
					e.printStackTrace();
				}
							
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
				writeConfig("antenna", editable.toString().toUpperCase().trim());
				GeneralVariables.antenna =  editable.toString().toUpperCase().trim();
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
					GeneralVariables.toModifier=editable.toString().toUpperCase().trim();
					writeConfig("toModifier", GeneralVariables.toModifier);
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
					writeConfig("civ", temp);
					GeneralVariables.civAddress = Integer.parseInt(temp, 16);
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
        setUtcTimeOffsetSpinner();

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
        binding.vibrate73Switch.setChecked(GeneralVariables.vibrateOn73);
        binding.vibrate73Switch.setOnCheckedChangeListener((button, checked) -> {
            GeneralVariables.vibrateOn73 = checked;
            writeConfig("vibrate73", checked ? "1" : "0");
        });
		
		// Theme
        setDarkMode();

        // Control mode: VOX, CAT
        setControlMode();

        //Connection type
        setConnectMode();


        //Help dialogs
        setHelpDialog();


        //OnItemSelected handlers for the spinners
        setSpinnerOnItemSelected();

        setupSectionTabs(savedInstanceState);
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
        binding.inputMyGridEdit.setText(GeneralVariables.getMyMaidenheadGrid());
        binding.inputMyGridEdit.addTextChangedListener(onGridEditorChanged);

        //My callsign
        binding.inputMycallEdit.removeTextChangedListener(onMyCallEditorChanged);
        binding.inputMycallEdit.setText(GeneralVariables.myCallsign);
        binding.inputMycallEdit.addTextChangedListener(onMyCallEditorChanged);
		
		String callsign = binding.inputMycallEdit.getText().toString().trim();
		if (callsign.isEmpty()) {
			TapTargetView.showFor(requireActivity(),
				TapTarget.forView(binding.inputMycallEdit, GeneralVariables.getStringFromResource(R.string.set_you_callsign), GeneralVariables.getStringFromResource(R.string.set_you_callsign_in_field))
					.outerCircleColor(android.R.color.holo_red_dark)
					.targetCircleColor(R.color.white)
					.titleTextSize(20)
					.descriptionTextSize(14)
					.outerCircleAlpha(0.8f)
					.titleTextColor(android.R.color.white)           // white title
					.descriptionTextColor(android.R.color.white)     // white description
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
        binding.modifierEdit.setText(GeneralVariables.toModifier);
        binding.modifierEdit.addTextChangedListener(onModifierEditorChanged);


        //CI-V address
        binding.civAddressEdit.removeTextChangedListener(onCIVAddressEditorChanged);
        binding.civAddressEdit.setText(GeneralVariables.getCivAddressStr());
        binding.civAddressEdit.addTextChangedListener(onCIVAddressEditorChanged);

        // Wavelog
        binding.wavelogUrlEdit.removeTextChangedListener(onWavelogUrlChanged);
        binding.wavelogUrlEdit.setText(GeneralVariables.wavelogUrl);
        binding.wavelogUrlEdit.addTextChangedListener(onWavelogUrlChanged);
        binding.wavelogApiKeyEdit.removeTextChangedListener(onWavelogApiKeyChanged);
        binding.wavelogApiKeyEdit.setText(GeneralVariables.wavelogApiKey);
        binding.wavelogApiKeyEdit.addTextChangedListener(onWavelogApiKeyChanged);
        binding.wavelogStationIdEdit.removeTextChangedListener(onWavelogStationIdChanged);
        binding.wavelogStationIdEdit.setText(GeneralVariables.wavelogStationId);
        binding.wavelogStationIdEdit.addTextChangedListener(onWavelogStationIdChanged);

		
        // QRZ settings
        binding.qrzApiKeyTextEdit.removeTextChangedListener(onQrzApiKeyChanged);
        binding.qrzApiKeyTextEdit.setText(GeneralVariables.getQrzApiKey());
        binding.qrzApiKeyTextEdit.addTextChangedListener(onQrzApiKeyChanged);
		
		//PSK Report
		//Save PSK Report option
        binding.pskReportSwitch.setOnCheckedChangeListener(null);
        binding.pskReportSwitch.setChecked(GeneralVariables.enablePskSpot); //PSK

		binding.pskReportSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
			@Override
			public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
				GeneralVariables.enablePskSpot = binding.pskReportSwitch.isChecked();
				if (binding.pskReportSwitch.isChecked()) {
					mainViewModel.databaseOpr.writeConfig("spotPSK", "1", null);
					GeneralVariables.enablePskSpotChange=true; //mark as changed
				} else {
					mainViewModel.databaseOpr.writeConfig("spotPSK", "0", null);
				}

			}
		});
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
        binding.inputAntennaEdit.setText(GeneralVariables.antenna);
        binding.inputAntennaEdit.addTextChangedListener(onAntennaEditorChanged);

		// SWR/ALC Alert
		binding.swrAlcAlertSwitch.setOnCheckedChangeListener(null);
        binding.swrAlcAlertSwitch.setChecked(GeneralVariables.enableswrAlcAlert); // SWR/Alc

		
		binding.swrAlcAlertSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
			@Override
			public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
				GeneralVariables.enableswrAlcAlert = binding.swrAlcAlertSwitch.isChecked();
				if (binding.swrAlcAlertSwitch.isChecked()) {
					mainViewModel.databaseOpr.writeConfig("swrAlert", "1", null);

				} else {
					mainViewModel.databaseOpr.writeConfig("swrAlert", "0", null);

				}

			}
		});

        //Radio model
        binding.rigNameSpinner.setSelection(GeneralVariables.modelNo);

	
		// Get the RigName object for this option
		
		
        //Serial data bits
        binding.dataBitsSpinner.setSelection(dataBitsSpinnerAdapter.getPosition(GeneralVariables.serialDataBits));
        //Serial stop bits
        binding.stopBitsSpinner.setSelection(stopBitsSpinnerAdapter.getPosition(GeneralVariables.serialStopBits));
        binding.parityBitsSpinner.setSelection(parityBitsSpinnerAdapter.getPosition(GeneralVariables.serialParity));
        //Baud rate
        binding.baudRateSpinner.setSelection(bauRateSpinnerAdapter.getPosition(
                GeneralVariables.baudRate));

        binding.enableWavelogSwitch.setOnCheckedChangeListener(null);
        binding.enableWavelogSwitch.setChecked(GeneralVariables.enableWavelog);
        binding.enableWavelogSwitch.setOnCheckedChangeListener((button, checked) -> {
            GeneralVariables.enableWavelog = checked;
            mainViewModel.databaseOpr.writeConfig("enableWavelog", checked ? "1" : "0", null);
        });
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
        binding.enableQrzSwitch.setChecked(GeneralVariables.enableQRZ);
        binding.enableQrzSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
                GeneralVariables.enableQRZ = binding.enableQrzSwitch.isChecked();
                if (binding.enableQrzSwitch.isChecked()) {
                    mainViewModel.databaseOpr.writeConfig("enableQRZ", "1", null);
                } else {
                    mainViewModel.databaseOpr.writeConfig("enableQRZ", "0", null);
                }
            }
        });

        //Save SWL option
        binding.saveSWLSwitch.setOnCheckedChangeListener(null);
        binding.saveSWLSwitch.setChecked(GeneralVariables.saveSWLMessage);

        binding.saveSWLSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
                GeneralVariables.saveSWLMessage = binding.saveSWLSwitch.isChecked();
                mainViewModel.databaseOpr.writeConfig("saveSWL", b ? "1" : "0", null);
            }
        });

        //Save SWL option
        binding.saveSWLQSOSwitch.setOnCheckedChangeListener(null);
        binding.saveSWLQSOSwitch.setChecked(GeneralVariables.saveSWL_QSO);

        binding.saveSWLQSOSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
                GeneralVariables.saveSWL_QSO = binding.saveSWLQSOSwitch.isChecked();
				Log.d(TAG, "GeneralVariables.saveSWL_QSO: " + GeneralVariables.saveSWL_QSO);
                if (binding.saveSWLQSOSwitch.isChecked()) {
					Log.d(TAG, "writeConfig saveSWLQSO:1 " );
                    mainViewModel.databaseOpr.writeConfig("saveSWLQSO", "1", null);
                } else {
					Log.d(TAG, "writeConfig saveSWLQSO:0 " );
                    mainViewModel.databaseOpr.writeConfig("saveSWLQSO", "0", null);
                }

            }
        });


        //Get the Maidenhead grid
        binding.configGetGridImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                String grid = MaidenheadGrid.getMyMaidenheadGrid(getContext(), (GeneralVariables.gpsPrecision*2+4));
				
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
                GeneralVariables.serialParity = 0;
                GeneralVariables.serialDataBits = 8;
                GeneralVariables.serialStopBits = 1;
                requireActivity().runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        binding.parityBitsSpinner.setSelection(
                                parityBitsSpinnerAdapter.getPosition(GeneralVariables.serialParity));
                        binding.dataBitsSpinner.setSelection(
                                dataBitsSpinnerAdapter.getPosition(GeneralVariables.serialDataBits));
                        binding.stopBitsSpinner.setSelection(
                                stopBitsSpinnerAdapter.getPosition(GeneralVariables.serialStopBits));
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
                            if (i == GeneralVariables.modelNo) return;
							GeneralVariables.modelNo = i;
							writeConfig("model", String.valueOf(i));
							setAddrAndBauRate(rigNameSpinnerAdapter.getRigName(i));
							GeneralVariables.rigName=rigNameSpinnerAdapter.getRigDesc(i);
							writeConfig("rigName", GeneralVariables.rigName);

							//Instruction set
							GeneralVariables.instructionSet = rigNameSpinnerAdapter.getRigName(i).instructionSet;
							writeConfig("instruction", String.valueOf(GeneralVariables.instructionSet));
							
							
							// Reconnect after switching radio
							
							
						}

						@Override
						public void onNothingSelected(AdapterView<?> adapterView) {
						}
					});


					binding.baudRateSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
						@Override
						public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
							GeneralVariables.baudRate = bauRateSpinnerAdapter.getValue(i);
							writeConfig("baudRate", String.valueOf(GeneralVariables.baudRate));
						}

						@Override
						public void onNothingSelected(AdapterView<?> adapterView) {
						}
					});

					//Serial data bits
					binding.dataBitsSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
						@Override
						public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
							GeneralVariables.serialDataBits =  dataBitsSpinnerAdapter.getValue(i);
							writeConfig("dataBits", String.valueOf(GeneralVariables.serialDataBits));
						}

						@Override
						public void onNothingSelected(AdapterView<?> adapterView) {

						}
					});

					//Serial stop bits
					binding.stopBitsSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
						@Override
						public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
							GeneralVariables.serialStopBits =  stopBitsSpinnerAdapter.getValue(i);
							writeConfig("stopBits", String.valueOf(GeneralVariables.serialStopBits));
						}

						@Override
						public void onNothingSelected(AdapterView<?> adapterView) {

						}
					});

					//Parity
					binding.parityBitsSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
						@Override
						public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
							GeneralVariables.serialParity =  parityBitsSpinnerAdapter.getValue(i);
							writeConfig("parityBits", String.valueOf(GeneralVariables.serialParity));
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
        GeneralVariables.civAddress = rigName.address;
        mainViewModel.setCivAddress();
        GeneralVariables.baudRate = rigName.bauRate;
        binding.civAddressEdit.setText(String.format("%X", rigName.address));
        binding.baudRateSpinner.setSelection(
                bauRateSpinnerAdapter.getPosition(rigName.bauRate));
    }

    /**
     * Set up the UTC offset spinner
     */
    private void setUtcTimeOffsetSpinner() {
		
        UtcOffsetSpinnerAdapter adapter = new UtcOffsetSpinnerAdapter(requireContext());

        requireActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                binding.utcTimeOffsetSpinner.setAdapter(adapter);
                adapter.notifyDataSetChanged();
                binding.utcTimeOffsetSpinner.setSelection((UtcTimer.delay / 100 + 75) / 5);
            }
        });
        binding.utcTimeOffsetSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
                UtcTimer.delay = i * 500 - 7500;//set delay
            }

            @Override
            public void onNothingSelected(AdapterView<?> adapterView) {

            }
        });

    }

	/**
	 * A logbook's bulk upload: a period spinner (today, this month, this year, all) and a button
	 * that queues those logged QSOs. The upload queue skips QSOs already confirmed and treats
	 * ones the logbook already has as done, so it is safe to press again.
	 */
	private void bindBulkUpload(Button button, Spinner period, String service, String configKey,
			java.util.function.IntSupplier saved, java.util.function.IntConsumer save) {
		period.setAdapter(new UploadQrzSpinnerAdapter(requireContext()));
		period.setSelection(saved.getAsInt());
		period.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
			@Override
			public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
				if (position == saved.getAsInt()) return;
				save.accept(position);
				writeConfig(configKey, String.valueOf(position));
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
		
        gpsSpinnerAdapter = new GpsSpinnerAdapter(requireContext());
		
		
        binding.precisionSpinner.setAdapter(gpsSpinnerAdapter);
		

		// OnItemSelectedListener saves the selected value
		binding.precisionSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
			@Override
			public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
				// Save the setting for the selected item
				String selectedPrecision = parent.getItemAtPosition(position).toString();
				String maidenheadGrid;
				
				// Save the specific setting by position or value
				if (position == GeneralVariables.gpsPrecision) return;
				writeConfig("gpsPrecision", selectedPrecision);
				GeneralVariables.gpsPrecision = position;

				maidenheadGrid=GeneralVariables.getMyMaidenheadGrid((GeneralVariables.gpsPrecision*2+4));
				/*maidenheadGrid=maidenheadGrid.substring(0, Math.min( (GeneralVariables.gpsPrecision*2+4),
																				maidenheadGrid.length() )
														);*/
				
				// Update if a GPS fix is available
				String Gpsgrid = MaidenheadGrid.getMyMaidenheadGrid(getContext() , (GeneralVariables.gpsPrecision*2+4));
                /*Gpsgrid = Gpsgrid.substring(0, Math.min( (GeneralVariables.gpsPrecision*2+4),
																				Gpsgrid.length() )
														);*/
				if (!Gpsgrid.equals("")) {
					maidenheadGrid=Gpsgrid;
                }													
														

				GeneralVariables.setMyMaidenheadGrid(maidenheadGrid);
				binding.inputMyGridEdit.setText(GeneralVariables.getMyMaidenheadGrid());
			}

			@Override
			public void onNothingSelected(AdapterView<?> parent) {
				// Default option, low precision
				writeConfig("gpsPrecision", "0");
				GeneralVariables.gpsPrecision = 0;
			}
		});

		// Select based on the saved setting
		int savedPrecision = GeneralVariables.gpsPrecision; // saved setting
		binding.precisionSpinner.setSelection(savedPrecision);

    }


    /**
     * Set up the baud rate list
     */
    private void setBauRateSpinner() {
        bauRateSpinnerAdapter = new BauRateSpinnerAdapter(requireContext());
        binding.baudRateSpinner.setAdapter(bauRateSpinnerAdapter);
    }

    /**
     * Set up the data bits list
     */
    private void setDataBitsSpinner(){
        dataBitsSpinnerAdapter = new SerialDataBitsSpinnerAdapter(requireContext());
        binding.dataBitsSpinner.setAdapter(dataBitsSpinnerAdapter);
    }

    /**
     * Set up the parity list
     */
    private void setParityBitsSpinner(){
        parityBitsSpinnerAdapter = new SerialParityBitsSpinnerAdapter(requireContext());
        binding.parityBitsSpinner.setAdapter(parityBitsSpinnerAdapter);
    }
    /**
     * Set up the stop bits list
     */
    private void setStopBitsSpinner(){
        stopBitsSpinnerAdapter = new SerialStopBitsSpinnerAdapter(requireContext());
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
        android.content.SharedPreferences prefs = requireContext().getSharedPreferences(
                HamlibModels.PREFERENCES, 0);
        HamlibModels.Model selected = HamlibModels.resolve(
                models, prefs.getInt(HamlibModels.MODEL_ID, 0));
        binding.hamlibModelSpinner.setSelection(selected == null ? 0 : models.indexOf(selected) + 1);
        binding.g90AccCompatibility.setChecked(prefs.getBoolean(HamlibModels.G90_ACC, false));
        binding.g90AccCompatibility.setOnCheckedChangeListener((button, checked) -> {
            if (prefs.getBoolean(HamlibModels.G90_ACC, false) == checked) return;
            prefs.edit().putBoolean(HamlibModels.G90_ACC, checked).apply();
            mainViewModel.onG90CompatibilityChanged();
        });
        binding.hamlibModelSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                int next = position > 0 && position <= models.size() ? models.get(position - 1).id : 0;
                HamlibModels.Model current = HamlibModels.resolve(
                        models, prefs.getInt(HamlibModels.MODEL_ID, 0));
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
                prefs.edit().putInt(HamlibModels.MODEL_ID, next).apply();
                updateHamlibModelVisibility();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
    }

    private void updateHamlibModelVisibility() {
        boolean hamlib = GeneralVariables.connectMode != ConnectMode.NETWORK;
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
        binding.audioBitsRadioGroup.clearCheck();
        binding.audio32BitsRadioButton.setChecked(GeneralVariables.audioOutput32Bit);
        binding.audio16BitsRadioButton.setChecked(!GeneralVariables.audioOutput32Bit);


		//BV6LC: the code does not implement this, so spare users from adjusting it
		binding.audio32BitsRadioButton.setChecked(true);
		GeneralVariables.audioOutput32Bit = true;
		binding.audio32BitsRadioButton.setEnabled(false);
		binding.audio16BitsRadioButton.setEnabled(false);

        View.OnClickListener listener = new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                int buttonId = binding.audioBitsRadioGroup.getCheckedRadioButtonId();
                GeneralVariables.audioOutput32Bit= buttonId ==binding.audio32BitsRadioButton.getId();
                writeConfig("audioBits", GeneralVariables.audioOutput32Bit? "1" : "0");
            }
        };

        binding.audio32BitsRadioButton.setOnClickListener(listener);
        binding.audio16BitsRadioButton.setOnClickListener(listener);

    }

    /**
     * Output audio sample rate setting
     */
    private void setAudioOutputRateMode() {
        binding.audioRateRadioGroup.clearCheck();
        binding.audio12kRadioButton.setChecked(GeneralVariables.audioSampleRate==12000);
        binding.audio24kRadioButton.setChecked(GeneralVariables.audioSampleRate==24000);
        binding.audio48kRadioButton.setChecked(GeneralVariables.audioSampleRate==48000);

        View.OnClickListener listener = new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (binding.audio12kRadioButton.isChecked()) GeneralVariables.audioSampleRate=12000;
                if (binding.audio24kRadioButton.isChecked()) GeneralVariables.audioSampleRate=24000;
                if (binding.audio48kRadioButton.isChecked()) GeneralVariables.audioSampleRate=48000;
                writeConfig("audioRate", String.valueOf(GeneralVariables.audioSampleRate));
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
        binding.distanceUnitRadioGroup.clearCheck();
        (GeneralVariables.useMiles ? binding.distanceMilesRadioButton : binding.distanceKmRadioButton).setChecked(true);
        View.OnClickListener listener = view -> {
            GeneralVariables.useMiles = view == binding.distanceMilesRadioButton;
            writeConfig("distanceUnit", GeneralVariables.useMiles ? "mi" : "km");
        };
        binding.distanceKmRadioButton.setOnClickListener(listener);
        binding.distanceMilesRadioButton.setOnClickListener(listener);
    }

	/**
     * Set dark mode
     */
    private void setDarkMode() {
        
		// Initialize the RadioButtons (without triggering the listener)
		binding.darkModeRadioGroup.setOnCheckedChangeListener(null);
		 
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
		
		binding.darkModeRadioGroup.setOnCheckedChangeListener((group, checkedId) -> {
			int newMode = 0;
			if (checkedId == R.id.darkMode0RadioButton) {
				newMode = 0;
			} else if (checkedId == R.id.darkMode1RadioButton) {
				newMode = 1;
			} else if (checkedId == R.id.darkMode2RadioButton) {
				newMode = 2;
			}
			
			// (1) Close the FloatView before switching theme (so it does not linger after Activity recreate)
			if (mainViewModel != null) {
				mainViewModel.showFloatView.postValue(false);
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
        binding.controlModeRadioGroup.clearCheck();

        switch (GeneralVariables.controlMode) {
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
                int buttonId = binding.controlModeRadioGroup.getCheckedRadioButtonId();
                if (buttonId == binding.ctrVOXradioButton.getId()) {
                    GeneralVariables.controlMode = ControlMode.VOX;
                } else if (buttonId == binding.ctrCATradioButton.getId()) {//CAT mode
                    GeneralVariables.controlMode = ControlMode.CAT;
					
					//neralVariables.hasShownUsbSelectDialog = false; // selecting CAT lets the user choose
					mainViewModel.getUsbDevice(); // trigger device selection
                } else if (buttonId == binding.ctrRTSradioButton.getId()) {//RTS mode
                    GeneralVariables.controlMode = ControlMode.RTS;
                } else if (buttonId == binding.ctrDTRradioButton.getId()) {//DTR mode
                    GeneralVariables.controlMode = ControlMode.DTR;
                }
                mainViewModel.setControlMode();//notify the radio control mode change
				
                //CI-V commands still work with both CAT and RTS; both use the serial port
                if (GeneralVariables.controlMode == ControlMode.CAT
                        || GeneralVariables.controlMode == ControlMode.RTS
                        || GeneralVariables.controlMode == ControlMode.DTR) {
                    if (!mainViewModel.isRigConnected()) {
						//GeneralVariables.hasShownUsbSelectDialog = false; // let the user choose
                        mainViewModel.getUsbDevice();
                    } else {
                        mainViewModel.setOperationBand();
                    }
                }
				/* Save Control Mode */
                writeConfig("ctrMode", String.valueOf(GeneralVariables.controlMode));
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
        requireContext().getSharedPreferences(HamlibModels.PREFERENCES, 0)
                .edit().putInt(HamlibModels.MODEL_ID, modelId).apply();
        HamlibModels.Model selected = HamlibModels.byId(hamlibModels, modelId);
        binding.hamlibModelSpinner.setSelection(hamlibModels.indexOf(selected) + 1);
        binding.g90AccCompatibility.setChecked(requireContext().getSharedPreferences(HamlibModels.PREFERENCES, 0)
                .getBoolean(HamlibModels.G90_ACC, false));
        boolean started = mainViewModel.connectDigibrig(address, pairing);
        if (started) {
            writeConfig("connectMode", String.valueOf(ConnectMode.DIGIBRIG));
            GeneralVariables.mutableconnectMode.postValue(ConnectMode.DIGIBRIG);
        }
        setConnectMode();
    }

    @Override public void onDigibrigPairingCancelled() {
        if (binding != null) setConnectMode();
    }

    private void setConnectMode() {
        updateHamlibModelVisibility();
        if (digibrigRadioButton == null) {
            digibrigRadioButton = new RadioButton(requireContext(), null, 0, R.style.SettingsRadio);
            digibrigRadioButton.setId(View.generateViewId());
            digibrigRadioButton.setText("Digibrig");

            binding.connectModeRadioGroup.addView(digibrigRadioButton);
        }
        if ((GeneralVariables.controlMode == ControlMode.CAT)
                //&& BluetoothConstants.checkBluetoothIsOpen()
            ) {
            //This should be VISIBLE
            binding.connectModeLayout.setVisibility(View.VISIBLE);
            binding.serialLayout.setVisibility(View.VISIBLE);
        } else {
            binding.connectModeLayout.setVisibility(View.GONE);
            binding.serialLayout.setVisibility(View.GONE);
        }
        binding.connectModeRadioGroup.clearCheck();
        switch (GeneralVariables.connectMode) {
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
                int buttonId = binding.connectModeRadioGroup.getCheckedRadioButtonId();
                int previousMode = GeneralVariables.connectMode;
                if (buttonId == digibrigRadioButton.getId()) {
                    new radio.yl3ask.ft8yl.digibrig.DigibrigPairingDialog()
                            .show(getChildFragmentManager(), "digibrig-pairing");
                    return;
                }
                if (buttonId == binding.cableConnectRadioButton.getId()) {
                    GeneralVariables.connectMode = ConnectMode.USB_CABLE;
					
					//neralVariables.hasShownUsbSelectDialog = false;  // let the user choose USB
					//inViewModel.getUsbDevice(); // trigger device selection
					
                } else if (buttonId == binding.bluetoothConnectRadioButton.getId()) {
                    GeneralVariables.connectMode = ConnectMode.BLUE_TOOTH;
                }else if (buttonId==binding.networkConnectRadioButton.getId()){
                    GeneralVariables.connectMode=ConnectMode.NETWORK;
                }
				
                if (previousMode == ConnectMode.DIGIBRIG
                        && GeneralVariables.connectMode != ConnectMode.DIGIBRIG
                        && mainViewModel != null) mainViewModel.disconnectRig();

                updateHamlibModelVisibility();
				/* Save Connect Mode */
                writeConfig("connectMode", String.valueOf(GeneralVariables.connectMode));
				
				
				// BV6LC trigger USB check
				if (mainViewModel == null) {
					Log.e("DEBUG", "mainViewModel is NULL! Cannot proceed setConnectMode");
					// Could return here to stop
					return;
				}
				
				
				GeneralVariables.mutableconnectMode.postValue(GeneralVariables.connectMode);
				if (GeneralVariables.connectMode == ConnectMode.USB_CABLE) {
					if (!mainViewModel.isRigConnected()) {
						mainViewModel.getUsbDevice();
					} else {
						mainViewModel.setOperationBand();
					}
				}

                //------Show the Bluetooth list, select, then connect
                if (GeneralVariables.connectMode == ConnectMode.BLUE_TOOTH) {
                    //Android 12+ requires a Bluetooth permission check:
                    new SelectBluetoothDialog(
							requireContext(),
							mainViewModel ,
							new SelectBluetoothDialog.OnBluetoothSelectedListener() {
								@Override
								public void onBluetoothSelected(String selectedDevice) {
								// Save the selected Bluetooth device string
								GeneralVariables.btName=selectedDevice;
								writeConfig("btName", GeneralVariables.btName);
								}
							}
					).show();
                }
				else
				{
				}

                //-----Show network radios (currently Flex), -------------------
                if (GeneralVariables.connectMode==ConnectMode.NETWORK){
                    //Open the network radio list dialog
                    if (GeneralVariables.instructionSet== InstructionSet.FLEX_NETWORK) {
                        new SelectFlexRadioDialog(requireContext(), mainViewModel).show();
                    }else if (GeneralVariables.instructionSet== InstructionSet.XIEGU_6100_FT8CNS) {
                        new SelectXieguRadioDialog(requireContext(), mainViewModel).show();
                    }
                    else if(GeneralVariables.instructionSet== InstructionSet.ICOM
                            ||GeneralVariables.instructionSet== InstructionSet.XIEGU_6100
                            ||GeneralVariables.instructionSet== InstructionSet.XIEGUG90S) {
                        new LoginIcomRadioDialog(requireContext(), mainViewModel).show();
                    }else {
                        ToastMessage.show(GeneralVariables.getStringFromResource(R.string.only_flex_supported));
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
    private void writeConfig(String KeyName, String Value) {
        mainViewModel.databaseOpr.writeConfig(KeyName, Value, null);
    }

    private void setHelpDialog() {
        //Callsign help
        binding.callsignHelpImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                    new HelpDialog(requireContext(), requireActivity()
                            , GeneralVariables.getStringFromResource(R.string.callsign_help)
                            , true).show();
            }
        });
        //Maidenhead grid help
        binding.maidenGridImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                    new HelpDialog(requireContext(), requireActivity()
                            , GeneralVariables.getStringFromResource(R.string.maidenhead_help)
                            , true).show();
            }
        });
        //Time offset help
        binding.timeOffsetImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                    new HelpDialog(requireContext(), requireActivity()
                            , GeneralVariables.getStringFromResource(R.string.timeoffset_help)
                            , true).show();
            }
        });
        //Serial parameters help
        binding.serialHelpImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                new HelpDialog(requireContext(), requireActivity()
                        , GeneralVariables.getStringFromResource(R.string.serial_setting_help)
                        , true).show();
            }
        });


        //ABOUT
        binding.aboutButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                new HelpDialog(requireContext(), requireActivity(), "readme.txt", true).show();
            }
        });
		
		
		//Debug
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
		
		
        //Operating mode
        binding.controlModeHelpImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                    new HelpDialog(requireContext(), requireActivity()
                            , GeneralVariables.getStringFromResource(R.string.controlMode_help)
                            , true).show();
            }
        });
        //CI-V address and baud rate help
        binding.baudRateHelpImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                    new HelpDialog(requireContext(), requireActivity()
                            , GeneralVariables.getStringFromResource(R.string.civ_help)
                            , true).show();
            }
        });
        //Radio model list
        binding.rigNameHelpImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                    new HelpDialog(requireContext(), requireActivity()
                            , GeneralVariables.getStringFromResource(R.string.rig_model_help)
                            , true).show();
            }
        });
        //Connection mode
        binding.connectModeHelpImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                    new HelpDialog(requireContext(), requireActivity()
                            , GeneralVariables.getStringFromResource(R.string.connectMode_help)
                            , true).show();
            }
        });

		//SWL help
        binding.swlHelpButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                    new HelpDialog(requireContext(), requireActivity()
                            , GeneralVariables.getStringFromResource(R.string.swlMode_help)
                            , true).show();
            }
        });


        //Audio output help
        binding.audioOutputImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                    new HelpDialog(requireContext(), requireActivity()
                            , GeneralVariables.getStringFromResource(R.string.audio_output_help)
                            , true).show();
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

		bindBulkUpload(binding.UploadQrzButton, binding.UploadQrzOptSpinner, "qrz", "qrzUploadOpt",
				() -> GeneralVariables.qrzUploadOpt, option -> GeneralVariables.qrzUploadOpt = option);
		bindBulkUpload(binding.uploadWavelogButton, binding.uploadWavelogOptSpinner, "wavelog", "wavelogUploadOpt",
				() -> GeneralVariables.wavelogUploadOpt, option -> GeneralVariables.wavelogUploadOpt = option);
		
		
        //Clear cache
        binding.clearCacheHelpButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                    new HelpDialog(requireContext(), requireActivity()
                            , GeneralVariables.getStringFromResource(R.string.clear_cache_data_help)
                            , true).show();
            }
        });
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
    private void setupSectionTabs(@Nullable Bundle state) {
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

		// 2) Remove the LocationListener if registered
        //}
		
		// 3) Remove the ScrollView listener
        binding.scrollView3.setOnScrollChangeListener(null);
		
        binding.settingsTabs.clearOnTabSelectedListeners();
		// 4) Release binding last
        digibrigRadioButton = null;
		binding = null; // release view memory to prevent leaks
	}

}


