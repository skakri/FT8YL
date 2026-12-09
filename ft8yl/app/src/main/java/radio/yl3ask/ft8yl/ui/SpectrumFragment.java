package radio.yl3ask.ft8yl.ui;
/**
 * 频谱图的主界面。
 * @author BGY70Z
 * @date 2023-03-20
 * @date 2025/7/2 BV6LC 增加onDestroyView
 */

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;

import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.digibrig.DigibrigConnector;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.databinding.FragmentSpectrumBinding;
import radio.yl3ask.ft8yl.timer.UtcTimer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import radio.yl3ask.ft8yl.spectrum.SpectrumListener;
import android.util.Log;

/**
 * A simple {@link Fragment} subclass.
 * create an instance of this fragment.
 */
public class SpectrumFragment extends Fragment {
    private static final String TAG = "SpectrumFragment";
    private FragmentSpectrumBinding binding;
    private MainViewModel mainViewModel;
    private SpectrumVfoEditor vfo;
    private int inputStatus;


    private int frequencyLineTimeOut = 0;//画频率线的时间量
	
	private boolean spectrumInited = false;


    //static {
    //    System.loadLibrary("ft8cn");
    //}


    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }
	
	@Override
	public void onDestroyView() {
        if (vfo != null) vfo.hide();
        vfo = null;
        inputStatus = 0;
		super.onDestroyView();
		spectrumInited = false;
		binding = null; 
	}


	private void initSpectrum() {
		Log.d("SpectrumFragment", "initSpectrum()");
		
		if (binding == null || mainViewModel == null) return;
		
		SpectrumListener listener = mainViewModel.spectrumListener;
		Log.d("SpectrumFragment",
			"listener=" + listener +
			", buffer=" + (listener != null ? listener.spectra : null));
		
		
		if (listener == null || listener.spectra == null) return;
		
		
		binding.columnarView.setShowBlock(true);
        binding.deNoiseSwitch.setChecked(mainViewModel.deNoise);//噪声抑制
        binding.waterfallView.setSpectrumSource(listener);
        listener.annotationChanges.observe(getViewLifecycleOwner(), changed -> {
            if (binding != null) binding.waterfallView.updateHistory();
        });
        setDeNoiseSwitchState();
        setMarkMessageSwitchState();

        binding.rulerFrequencyView.setFreq(Math.round(GeneralVariables.getBaseFrequency()));


        //原始频谱开关
        binding.deNoiseSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
                mainViewModel.deNoise = b;
                setDeNoiseSwitchState();
            }
        });
        //标记消息开关
        binding.showMessageSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
                mainViewModel.markMessage = b;
                setMarkMessageSwitchState();
            }
        });

		

        //当声音变化，画频谱
        mainViewModel.spectrumListener.spectra.observe(getViewLifecycleOwner(), new Observer<SpectrumListener.Frame>() {
            @Override
            public void onChanged(SpectrumListener.Frame frame) {
                drawSpectrum(frame);
            }
        });



        //观察解码的时长
        mainViewModel.getDecodeDurationMs().observe(getViewLifecycleOwner(), new Observer<Long>() {
            @SuppressLint("DefaultLocale")
            @Override
            public void onChanged(Long aLong) {
                binding.decodeDurationTextView.setText(String.format(
                        //GeneralVariables.getStringFromResource(R.string.decoding_takes_milliseconds), aLong));
						 GeneralVariables.getStringFromResource(R.string.decoding_takes_milliseconds), aLong) + (aLong > (GeneralVariables.transmitDelay+GeneralVariables.pttDelay) ? "⚠️" :"")  );
            }
        });
        binding.freqBandTextView.setOnClickListener(view -> new FreqDialog(requireContext(), mainViewModel).show());
        //显示UTC时间
        mainViewModel.timerSec.observe(getViewLifecycleOwner(), new Observer<Long>() {
            @Override
            public void onChanged(Long aLong) {
                binding.timersTextView.setText(UtcTimer.formatUtcTime(aLong));
                if (vfo == null || !vfo.isShown()) updateRadioShortcut(false);
                updateOperatingControls();
            }
        });


        SpectrumFrequencySwipe touchListener = new SpectrumFrequencySwipe(mainViewModel,
                binding.waterfallView, binding.columnarView, binding.rulerFrequencyView,
                () -> frequencyLineTimeOut = 9600 / SpectrumListener.HOP_MS);
        vfo = new SpectrumVfoEditor(mainViewModel, binding.columnarView,
                binding.spectrumVfo, getViewLifecycleOwner(), this::updateRadioShortcut);
        binding.waterfallView.setTrackReceiveDial(true);
        mainViewModel.spectrumDialPreview.observe(getViewLifecycleOwner(),
                hz -> binding.waterfallView.previewReceiveDial(hz == null ? 0 : hz));

        binding.waterfallView.setOnTouchListener((view, event) ->
                vfo.onWaterfallTouch(view, event) || touchListener.onTouch(view, event));
        binding.spectrumOperatingMode.setOnClickListener(v -> {
            String[] modes = {"MGM FT8", "MGM FT4", "Phone"};
            int current = GeneralVariables.phoneMode ? 2 : GeneralVariables.isFT4 ? 1 : 0;
            new androidx.appcompat.app.AlertDialog.Builder(requireContext()).setTitle("Operating mode")
                    .setSingleChoiceItems(modes, current, (dialog, selected) -> {
                        mainViewModel.setOperatingMode(selected == 2, selected == 1);
                        dialog.dismiss();
                    }).show();
        });
        binding.spectrumListen.setOnClickListener(v -> {
            if (Boolean.TRUE.equals(mainViewModel.listening.getValue())) mainViewModel.stopListening();
            else mainViewModel.startListening();
        });
        mainViewModel.phoneMode.observe(getViewLifecycleOwner(), mode -> {
            updateOperatingControls();
            binding.rulerFrequencyView.invalidate();
            binding.waterfallView.showFrequencyGuide(-1);
            binding.columnarView.showFrequencyGuide(-1);
        });
        mainViewModel.listening.observe(getViewLifecycleOwner(), active -> updateOperatingControls());
        mainViewModel.radioPanel.observe(getViewLifecycleOwner(), radio -> updateOperatingControls());
        GeneralVariables.mutableIsFT4.observe(getViewLifecycleOwner(), ft4 -> updateOperatingControls());
        mainViewModel.ft8TransmitSignal.mutableIsTransmitting.observe(getViewLifecycleOwner(),
                active -> updateOperatingControls());
        mainViewModel.transmitRow.observe(getViewLifecycleOwner(), row -> binding.columnarView.setTransmitText(
                row == null || row.transmitDoneAt != 0 ? null : Math.round(row.freq_hz) + " Hz   " + row.getMessageText(true)));


        return ;
	}


    @SuppressLint("ClickableViewAccessibility")
    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
								 
        binding = FragmentSpectrumBinding.inflate(inflater, container, false);
		return binding.getRoot();
        
    }
	
	
	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		
		mainViewModel = new ViewModelProvider(requireActivity())
            .get(MainViewModel.class);

		mainViewModel.isReady.observe(getViewLifecycleOwner(), ready -> {
			if (Boolean.TRUE.equals(ready) && !spectrumInited) {
				spectrumInited = true;
				initSpectrum(); // 👈 真正初始化
			}
		});
	}



    @Override public void onStop() {
        if (vfo != null) vfo.hide();
        super.onStop();
    }

    private void updateRadioShortcut(boolean editorOpen) {
        if (binding == null) return;
        binding.freqBandTextView.setText(editorOpen ? "" :
                radio.yl3ask.ft8yl.rigs.BaseRigOperation.getFrequencyStr(GeneralVariables.band));
        binding.freqBandTextView.setContentDescription(editorOpen ? getString(R.string.spectrum_radio_controls) : null);
        binding.freqBandTextView.setCompoundDrawablesRelativeWithIntrinsicBounds(
                0, 0, editorOpen ? R.drawable.lucide_sliders_horizontal : 0, 0);
    }

    private void updateOperatingControls() {
        if (binding == null) return;
        binding.spectrumOperatingMode.setText(GeneralVariables.phoneMode ? "Phone"
                : GeneralVariables.isFT4 ? "MGM FT4" : "MGM FT8");
        int digitalVisibility = GeneralVariables.phoneMode ? View.INVISIBLE : View.VISIBLE;
        int status = receiveStatus();
        if (status != inputStatus) {
            inputStatus = status;
            if (status != 0) {
                binding.columnarView.setWaveData(null);
                binding.spectrumInputStatus.setText(status);
            }
            binding.spectrumInputStatus.setVisibility(status == 0 ? View.GONE : View.VISIBLE);
        }
        binding.decodeDurationTextView.setVisibility(status == 0 && mainViewModel.hasRecentDecode()
                ? digitalVisibility : View.INVISIBLE);
        binding.showMessageSwitch.setVisibility(digitalVisibility);
        binding.spectrumOperatingMode.setEnabled(!mainViewModel.isTransmitAudioActive());
        binding.spectrumListen.setVisibility(mainViewModel.canListen() ? View.VISIBLE : View.GONE);
        boolean listening = Boolean.TRUE.equals(mainViewModel.listening.getValue());
        binding.spectrumListen.setText(listening ? R.string.spectrum_stop : R.string.spectrum_listen);
        binding.spectrumListen.setContentDescription(getString(listening
                ? R.string.spectrum_stop_listening : R.string.spectrum_listen));
    }

    // Digibrig pauses receive audio while transmitting; packets and spectrum frames need a moment to resume.
    private static final long RECEIVE_RESUME_GRACE_MS = 3000; // ponytail: fixed grace, measure router resume time if it still flashes
    private long transmitAudioSeenAt;

    private int receiveStatus() {
        if (!mainViewModel.hamRecorder.isRunning()) return R.string.spectrum_paused;
        long now = android.os.SystemClock.elapsedRealtime();
        if (mainViewModel.isTransmitAudioActive()) transmitAudioSeenAt = now;
        boolean resumingAfterTransmit = transmitAudioSeenAt != 0 && now - transmitAudioSeenAt < RECEIVE_RESUME_GRACE_MS;
        if (GeneralVariables.connectMode == ConnectMode.DIGIBRIG) {
            DigibrigConnector connector = mainViewModel.receiveDigibrig();
            if (connector == null) return R.string.spectrum_disconnected;
            if (connector.isRetryingConnection()) return R.string.spectrum_reconnecting;
            if (!connector.hasRecentAudio() && !resumingAfterTransmit) return R.string.spectrum_waiting;
        }
        if (resumingAfterTransmit) return 0;
        return mainViewModel.spectrumListener.hasRecentFrame() ? 0 : R.string.spectrum_waiting;
    }

    public void drawSpectrum(SpectrumListener.Frame frame) {
        if (binding == null || frame == null) {
            return;
        }
        if (frequencyLineTimeOut > 0 && --frequencyLineTimeOut == 0) {
            binding.waterfallView.showFrequencyGuide(-1);
            binding.columnarView.showFrequencyGuide(-1);
        }
        if (inputStatus == 0 && binding.columnarView.getVisibility() == View.VISIBLE) binding.columnarView.setWaveData(frame.bins);
        binding.waterfallView.updateHistory();
    }

    private void setDeNoiseSwitchState() {
        if (mainViewModel.deNoise) {
            binding.deNoiseSwitch.setText(getString(R.string.de_noise));
        } else {
            binding.deNoiseSwitch.setText(getString(R.string.raw_spectrum_data));
        }
    }
    private void setMarkMessageSwitchState(){
        binding.waterfallView.setMarkMessages(mainViewModel.markMessage);
        if (mainViewModel.markMessage) {
            binding.showMessageSwitch.setText(getString(R.string.markMessage));
        } else {
            binding.showMessageSwitch.setText(getString(R.string.unMarkMessage));
        }
    }

    //public native void getFFTData(int[] data, int fftData[]);

    //public native void getFFTDataFloat(float[] data ,int fftData[]);



    //public native void getFFTDataRaw(int[] data, int fftData[]);
    //public native void getFFTDataRawFloat(float[] data,int fftData[]);

}