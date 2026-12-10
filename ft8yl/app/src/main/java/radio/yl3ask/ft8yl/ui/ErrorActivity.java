/**
 * ErrorActivity: lets the user view the error message
 * @author BV6LC
 * @date 2025/1/1
 * @date 2025/7/1 Removed sending via email, so Google does not detect the word Email
 */


package radio.yl3ask.ft8yl.ui;

import androidx.appcompat.app.AppCompatActivity;
import android.os.Bundle;
import android.util.Log;

import android.content.Intent;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;

import android.widget.TextView;
import android.widget.Button;
import android.widget.Toast;
import android.view.View;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;


import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.MainActivity;

import radio.yl3ask.ft8yl.GeneralVariables;

public class ErrorActivity extends AppCompatActivity {
	
	private String errorMessage = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
		//Log.i("ErrorActivity", "Received error_message: " + getIntent().getStringExtra("error_message"));
		Log.i("ErrorActivity", "Error log path received: " + getIntent().getStringExtra("error_log_path"));
        setContentView(R.layout.activity_error);


		// Prompt message
        TextView errorTitle = findViewById(R.id.errorTitle);
		
		//String errorMessage = getIntent().getStringExtra("error_title");
		
        //errorTitle.setText(getString(R.string.error_title)); // localized message from resources
		errorTitle.setText(getIntent().getStringExtra("error_title")); // localized message from resources
		
		// Get the passed error message
		TextView errorTextView = findViewById(R.id.errorTextView);
		errorTextView.setMovementMethod(new android.text.method.ScrollingMovementMethod());

		
		String filePath = getIntent().getStringExtra("error_log_path"); // file path from the Intent
		if (filePath != null) {
			StringBuilder logBuilder = new StringBuilder();
			try (BufferedReader reader = new BufferedReader(new FileReader(filePath))) {
				String line;
				while ((line = reader.readLine()) != null) {
					logBuilder.append(line).append("\n");
				}
				errorMessage = logBuilder.toString();
			} catch (IOException e) {
				errorMessage = "Failed to read the error log: " + e.getMessage();
			}
		} else {
			errorMessage = "No error log path received.";
		}
		
		if (errorMessage == null || errorMessage.trim().isEmpty()) {
			errorMessage = "Great news!!\n\rNo crash records found.\n\r73 DE BV6LC";
		}

		errorTextView.setText(errorMessage);  // show the error

        // Button: copy error message
        Button copyButton = findViewById(R.id.copyButton);
        copyButton.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = ClipData.newPlainText("Error Message", errorMessage);
            clipboard.setPrimaryClip(clip);
            Toast.makeText(this, R.string.copy_success, Toast.LENGTH_SHORT).show();
        });


		// Button: restart the app
		Button restartButton = findViewById(R.id.restartButton);
		restartButton.setOnClickListener(v -> {
			Intent intent = new Intent(this, MainActivity.class);
			//Intent intent = new Intent(this, radio.yl3ask.ft8yl.MainActivity.class);
			intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
			startActivity(intent);
			finish();
		});

		// Button: exit the app
		Button exitButton = findViewById(R.id.exitButton);
		exitButton.setOnClickListener(v -> {
			Toast.makeText(this, "Application is closing", Toast.LENGTH_SHORT).show();
			finishAffinity(); // close all activities
			System.exit(0);   // terminate the app
		});
		
		// Button: Clear Log
		Button ClearButton = findViewById(R.id.ClearButton);
		ClearButton.setOnClickListener(v -> {
			Toast.makeText(this, "Clear error message", Toast.LENGTH_SHORT).show();
			GeneralVariables.clearLogFile();

			// Show the error message
			errorTextView.setText("");
			
			
			//finishAffinity(); // close all activities
			//System.exit(0);   // terminate the app
		});
		
		
		
		if( "1".equals(getIntent().getStringExtra("debug")) ) // 0 means the crash screen
		{
			restartButton.setVisibility(View.GONE); // hide but keep its space
			exitButton.setVisibility(View.GONE);
		}

        //// Report button
        //Button reportButton = findViewById(R.id.reportButton);
        //reportButton.setOnClickListener(v -> {
        //    // Send the error message to the developer
        //    sendErrorReport(errorMessage);
        //});
    }

	/*
    private void sendErrorReport(String errorMessage) { //email sending removed
        Intent emailIntent = new Intent(Intent.ACTION_SEND);
        emailIntent.setType("text/plain");
        emailIntent.putExtra(Intent.EXTRA_EMAIL, new String[]{"developer@example.com"});
        emailIntent.putExtra(Intent.EXTRA_SUBJECT, "App Crash Report");
        emailIntent.putExtra(Intent.EXTRA_TEXT, errorMessage);

        try {
            startActivity(Intent.createChooser(emailIntent, "Send email..."));
        } catch (android.content.ActivityNotFoundException ex) {
            Toast.makeText(this, "No email clients installed.", Toast.LENGTH_SHORT).show();
        }
    }
	*/
}