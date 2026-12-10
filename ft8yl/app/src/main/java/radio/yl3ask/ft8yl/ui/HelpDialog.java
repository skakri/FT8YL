package radio.yl3ask.ft8yl.ui;
/**
 * Help dialog.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.text.Html; //BV6LC
import android.text.method.LinkMovementMethod; //BV6LC

import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;

import radio.yl3ask.ft8yl.BuildConfig;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;

import java.io.IOException;
import java.io.InputStream;
import java.util.Timer;
import java.util.TimerTask;

import android.os.Handler;
import android.os.Looper;

public class HelpDialog extends Dialog {
    private static final String TAG = "HelpDialog";
    private final Context context;
    //private final Activity activity;
    private final String msg;
    private ImageView upImageView;
    private ImageView downImageView;
    private ScrollView scrollView;
    private TextView messageTextView;
    private TextView appNameTextView;
    private TextView buildVersionTextView;
    
	//private final Timer timer=new Timer();
	//private Timer timer;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable scrollUpdater = new Runnable() {
        @Override
        public void run() {
            if (isShowing()) {
                setImageVisible();
                handler.postDelayed(this, 500);
            }
        }
    };
	
	

    public HelpDialog(@NonNull Context context,Activity activity,String str, boolean fromFile) {
        super(context, R.style.HelpDialog);
        this.context = context;
        //this.activity=activity;
        if (fromFile) {
            String text = getTextFromAssets(str);
            // The About text carries the open-source notices that must ship with the app.
            String notices = "readme.txt".equals(str) ? getTextFromAssets("third-party/THIRD-PARTY-NOTICES.md") : null;
            if (text != null && notices != null)
                text += "<hr><small>" + android.text.TextUtils.htmlEncode(notices).replace("\n", "<br>") + "</small>";
            msg = text;
        } else {
            msg = str;
        }

    }


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.help_dialog_layout);
        messageTextView = (TextView) findViewById(R.id.helpMessage);
        appNameTextView = (TextView) findViewById(R.id.appNameTextView);
        buildVersionTextView = (TextView) findViewById(R.id.buildVersionTextView);
		messageTextView.setText(Html.fromHtml(msg)); //BV6LC
		messageTextView.setMovementMethod(LinkMovementMethod.getInstance());
        upImageView = (ImageView) findViewById(R.id.scrollUpImageView);
        downImageView = (ImageView) findViewById(R.id.scrollDownImageView);
        scrollView = (ScrollView) findViewById(R.id.helpScrollView);
        upImageView.setVisibility(View.INVISIBLE);
        downImageView.setVisibility(View.INVISIBLE);
        appNameTextView.setText(GeneralVariables.getStringFromResource(R.string.app_name));
        buildVersionTextView.setText(BuildConfig.VERSION_NAME);

        scrollView.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View view, int i, int i1, int i2, int i3) {
                Log.d(TAG, String.format("onCreate: getMeasuredHeight:%d, getHeight:%d scroll height:%d"
                        , messageTextView.getMeasuredHeight(), messageTextView.getHeight(),scrollView.getHeight()));


            }
        });

        Button getNewButton=(Button) findViewById(R.id.getNewVersionButton);
        getNewButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                jumpUriToBrowser(context,"https://github.com/skakri/FT8YL");
            }
        });

        
		// Use a Handler to update the scroll icons periodically
		handler.postDelayed(scrollUpdater, 10);
        // Cancel updates when the dialog is dismissed, dropping the Activity reference
        setOnDismissListener(d -> handler.removeCallbacks(scrollUpdater));
		
		
		
    }

    private  void jumpUriToBrowser(Context context,String url){
        Intent intent=new Intent();
        intent.setAction(Intent.ACTION_VIEW);
        Uri uri=Uri.parse(url);
        intent.setData(uri);
        context.startActivity(intent);
    }

    private void setImageVisible(){
        if (scrollView.getScrollY() == 0) {
            upImageView.setVisibility(View.INVISIBLE);
        } else {
            upImageView.setVisibility(View.VISIBLE);
        }

        if (scrollView.getMeasuredHeight() <= messageTextView.getMeasuredHeight()-scrollView.getScrollY()) {
            downImageView.setVisibility(View.VISIBLE);
        } else {
            downImageView.setVisibility(View.INVISIBLE);
        }
    }


    @Override
    public void show() {
        super.show();
        WindowManager.LayoutParams params = getWindow().getAttributes();
        //Dialog size: 60% of the screen
        int height=getWindow().getWindowManager().getDefaultDisplay().getHeight();
        int width=getWindow().getWindowManager().getDefaultDisplay().getWidth();
        params.height = (int) (height * 0.6);
        if (width>height) {
            params.width = (int) (width * 0.6);
            params.height = (int) (height * 0.9);
        }else {
            params.width= (int) (width * 0.8);
            params.height = (int) (height * 0.5);
        }
        getWindow().setAttributes(params);

    }
	
	
	@Override
	public void onDetachedFromWindow() {
	  super.onDetachedFromWindow();
	  handler.removeCallbacks(scrollUpdater);
	}



    public String getTextFromAssets(String fileName) {
        AssetManager assetManager = context.getAssets();
        try {
            try (InputStream inputStream = assetManager.open(fileName)) {
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = inputStream.read(buffer)) != -1) bytes.write(buffer, 0, n);
                return bytes.toString("UTF-8");
            }

        } catch (IOException e) {
            e.printStackTrace();
            return null;
        }
    }

}
