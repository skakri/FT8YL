package radio.yl3ask.ft8yl.ui;
/**
 * Custom view with waterfall, frequency bars and ruler.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.Switch;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;


import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.spectrum.SpectrumListener;

import java.util.Arrays;
import androidx.lifecycle.LifecycleOwner;

import androidx.lifecycle.ViewTreeLifecycleOwner;

import android.content.res.TypedArray;

public class SpectrumView extends ConstraintLayout {
	private static final String TAG = "[SpectrumView]";
    private MainViewModel mainViewModel;
    private ColumnarView columnarView;
    private Switch controlDeNoiseSwitch;
    private Switch controlShowMessageSwitch;
    private WaterfallView waterfallView;
    private RulerFrequencyView rulerFrequencyView;
    private Fragment fragment;


    private int frequencyLineTimeOut = 0;//how long to draw the frequency line
	
	private SpectrumRenderOptions renderOptions =
            new SpectrumRenderOptions(); // default FULL
	private MainViewModel viewModel;
    private LifecycleOwner owner;
	
	private boolean observerRegistered = false; // avoid observing twice
    	
			
			

    //static {
    //    System.loadLibrary("ft8cn");
    //}



    public SpectrumView(@NonNull Context context) {
        super(context);
    }

    public SpectrumView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        //View view = (View) View.inflate(context, R.layout.spectrum_layout,this);
		View.inflate(context, R.layout.spectrum_layout, this);
		
		TypedArray ta = context.obtainStyledAttributes(attrs, R.styleable.SpectrumView);
		int mode = ta.getInt(R.styleable.SpectrumView_spectrumMode, 0);
		ta.recycle();

		renderOptions = (mode == 0)
				? SpectrumRenderOptions.simple()
				: SpectrumRenderOptions.full();
		
		
    }
	
	
	
	
	public void run(MainViewModel mainViewModel, Fragment fragment) {
		// Default to FULL or another desired mode
		run(mainViewModel, fragment, new SpectrumRenderOptions());
	}

    @SuppressLint("ClickableViewAccessibility")
    public void run(MainViewModel mainViewModel , Fragment fragment,SpectrumRenderOptions options){
		Log.d("SPECTRUM_FLOW", "SpectrumView.run() called");
		this.viewModel = mainViewModel;
		
		LifecycleOwner owner = ViewTreeLifecycleOwner.get(this);
		if (owner == null) {
			Log.w(TAG, "SpectrumView.run(): ViewTreeLifecycleOwner is null, retry...");
			post(() -> run(mainViewModel, fragment, options));
			return;
		}
		this.owner = owner;
		
		
		
		
		if (options != null) {
			this.renderOptions = options;   // override only when set externally
		}		
		
		
		
		
        //this.mainViewModel = MainViewModel.getInstance(null);
		//this.mainViewModel = MainViewModel.getInstance();
		
		Log.d(TAG, "run() started");
		
		// ===== Avoid crashing if MainViewModel / SpectrumListener are not initialized yet =====
		if (mainViewModel == null) {
			Log.e(TAG, "SpectrumView.run(): mainViewModel is null");
			return;
		}
		if (mainViewModel.spectrumListener == null) {
			//Log.e(TAG, "SpectrumView.run(): spectrumListener is null, skip SpectrumView init");
			Log.w(TAG, "SpectrumView.run(): spectrumListener not ready, retry...");
			postDelayed(() -> run(mainViewModel, fragment, renderOptions), 100);
			return;
		}
		if (mainViewModel.spectrumListener.spectra == null) {
			Log.w(TAG, "SpectrumView.run(): spectra not ready, retry...");
			postDelayed(() -> run(mainViewModel, fragment, renderOptions), 100);
			return;
		}
		
		
		
		this.mainViewModel = mainViewModel;
		
        this.fragment=fragment;
        columnarView=findViewById(R.id.controlColumnarView);
        controlDeNoiseSwitch=findViewById(R.id.controlDeNoiseSwitch);
        waterfallView=findViewById(R.id.controlWaterfallView);
        waterfallView.setFadeLabelsAtBottom(true);
        waterfallView.setSpectrumSource(mainViewModel.spectrumListener);
        waterfallView.setMarkMessages(mainViewModel.markMessage);
        rulerFrequencyView=findViewById(R.id.controlRulerFrequencyView);
        controlShowMessageSwitch=findViewById(R.id.controlShowMessageSwitch);
		
		



		if (rulerFrequencyView != null) {
			rulerFrequencyView.setFreq(Math.round(GeneralVariables.getBaseFrequency()));
		}	


        //Raw spectrum switch
        controlDeNoiseSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
                mainViewModel.deNoise = b;
                setDeNoiseSwitchState();
            }
        });
        //Message marker switch
        controlShowMessageSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
                mainViewModel.markMessage = b;
                setMarkMessageSwitchState();
            }
        });

        //Update the spectrum when audio changes
		if (fragment == null) {
			Log.e(TAG, "SpectrumView.run(): fragment is null");
			return;
		}
		
		
		if (fragment != null) {
			//mainViewModel.spectrumListener.spectra.removeObservers(fragment.getViewLifecycleOwner());
			
			if (!observerRegistered) {
                mainViewModel.spectrumListener.annotationChanges.observe(owner, changed -> {
                    if (waterfallView != null) waterfallView.updateHistory();
                });
				observerRegistered = true;
				mainViewModel.spectrumListener.spectra.observe(
						owner,
						ints -> drawSpectrum(ints)
				);
			}
			
			

			
			Log.d("SpectrumView", "drawSpectrum");
		} else {
			Log.e("SpectrumView", "Fragment is null!!!");
		}


        //Touch action on the spectrum
        SpectrumFrequencySwipe touchListener = new SpectrumFrequencySwipe(mainViewModel,
                waterfallView, columnarView, rulerFrequencyView,
                () -> frequencyLineTimeOut = 9600 / SpectrumListener.HOP_MS);
        waterfallView.setOnTouchListener(touchListener);
		// Apply render options last (so the state is correct)
		applyRenderOptions();
		//if (!renderOptions.simpleMode) {
		//	setDeNoiseSwitchState();
		//	setMarkMessageSwitchState();
		//}

		// =========================
		// Force-pull the current FFT once
		// =========================
		post(() -> {
			if (this.mainViewModel == null
					|| this.mainViewModel.spectrumListener == null) {
				return;
			}

			SpectrumListener.Frame buf = this.mainViewModel.spectrumListener.spectra.getValue();
			if (buf != null) {
				Log.d(TAG, "force drawSpectrum from cached FFT");
				drawSpectrum(buf);
			}
		});



    }
    private void setDeNoiseSwitchState() {
        if (mainViewModel==null) return;
        controlDeNoiseSwitch.setChecked(mainViewModel.deNoise);
        if (mainViewModel.deNoise) {
            controlDeNoiseSwitch.setText(GeneralVariables.getStringFromResource(R.string.de_noise));
        } else {
            controlDeNoiseSwitch.setText(GeneralVariables.getStringFromResource(R.string.raw_spectrum_data));
        }
    }
    private void setMarkMessageSwitchState(){
        waterfallView.setMarkMessages(mainViewModel.markMessage);
        if (mainViewModel.markMessage) {
            controlShowMessageSwitch.setText(GeneralVariables.getStringFromResource(R.string.markMessage));
        } else {
            controlShowMessageSwitch.setText(GeneralVariables.getStringFromResource(R.string.unMarkMessage));
        }
    }




    public void drawSpectrum(SpectrumListener.Frame frame) {
        if (frame == null || columnarView == null || waterfallView == null) {
            return;
        }
        if (!renderOptions.simpleMode && frequencyLineTimeOut > 0 && --frequencyLineTimeOut == 0) {
            waterfallView.showFrequencyGuide(-1);
            columnarView.showFrequencyGuide(-1);
        }
        columnarView.setWaveData(frame.bins);
        waterfallView.updateHistory();
    }


	public void unregisterObservers() {
		if (mainViewModel != null && fragment != null) {
			try {
				//mainViewModel.spectrumListener.spectra.removeObservers(fragment.getViewLifecycleOwner());
				//mainViewModel.mutableIsDecoding.removeObservers(fragment.getViewLifecycleOwner());
				Log.d(TAG, "unregisterObservers(): Observers removed");
			} catch (Exception e) {
				Log.e(TAG, "unregisterObservers() failed: " + e.getMessage());
			}
		}
	}
	
	
	// Stop -------------
	public void stop() {
		// Stop any periodic refresh / animation / handler threads (if any)
		frequencyLineTimeOut = 0;

		// Clear UI cached data
		if (columnarView != null) {
			columnarView.setWaveData(null);
		}

		if (waterfallView != null) {
			waterfallView.setSpectrumSource(null);
		}

		// Clear touch state
		if (waterfallView != null) {
			waterfallView.showFrequencyGuide(-1);
		}
		if (columnarView != null) {
			columnarView.showFrequencyGuide(-1);
		}

		if (mainViewModel != null
            && mainViewModel.spectrumListener != null
            && owner != null) {
                mainViewModel.spectrumListener.annotationChanges.removeObservers(owner);
				mainViewModel.spectrumListener.spectra.removeObservers(owner);
		}

		observerRegistered = false;  
		Log.d(TAG, "SpectrumView stopped.");
	} //-----Stop
	
	// ---- Release
	public void release() {
		stop();  // make sure it is stopped first

		// Remove LiveData observers
		unregisterObservers();

		// Clear references (faster GC)
		columnarView = null;
		waterfallView = null;
		rulerFrequencyView = null;
		controlDeNoiseSwitch = null;
		controlShowMessageSwitch = null;
		mainViewModel = null;
		fragment = null;

		Log.d(TAG, "SpectrumView released.");
	} // ---- Release
	
	
	private void applyRenderOptions() {
		Log.d(TAG, "applyRenderOptions simpleMode=" + renderOptions.simpleMode);
		if (renderOptions == null) return;

		if (renderOptions.simpleMode) {
			// simple mode: hide control buttons
			if (controlDeNoiseSwitch != null) {
				controlDeNoiseSwitch.setVisibility(View.GONE);
			}
			if (controlShowMessageSwitch != null) {
				controlShowMessageSwitch.setVisibility(View.GONE);
			}
		} else {
			// full mode: show control buttons
			if (controlDeNoiseSwitch != null) {
				controlDeNoiseSwitch.setVisibility(View.VISIBLE);
			}
			if (controlShowMessageSwitch != null) {
				controlShowMessageSwitch.setVisibility(View.VISIBLE);
			}
		}
	}
	
	public SpectrumRenderOptions getRenderOptions() {
		return renderOptions;
	}




}
