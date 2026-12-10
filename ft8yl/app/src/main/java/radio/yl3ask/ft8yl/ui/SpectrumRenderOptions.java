// SpectrumRenderOptions.java
package radio.yl3ask.ft8yl.ui;

public class SpectrumRenderOptions {
    public boolean simpleMode = false;
    public boolean showWaterfall = true;
    public boolean showGrid = true;
    public int fftSkip = 1; // 1=full, 2=draw every 2nd frame


	
	public static SpectrumRenderOptions simple() {
        SpectrumRenderOptions o = new SpectrumRenderOptions();
        o.simpleMode = true;
        return o;
    }

    public static SpectrumRenderOptions full() {
        SpectrumRenderOptions o = new SpectrumRenderOptions();
        o.simpleMode = false;
        return o;
    }
	
	
	
}