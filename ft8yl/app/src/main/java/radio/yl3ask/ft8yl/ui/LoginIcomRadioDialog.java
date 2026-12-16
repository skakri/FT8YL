package radio.yl3ask.ft8yl.ui;

import static radio.yl3ask.ft8yl.AppContext.preferences;
import static radio.yl3ask.ft8yl.AppContext.settings;
/**
 * Network mode login dialog for ICOM.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;

import androidx.annotation.NonNull;

import radio.yl3ask.ft8yl.GeneralVariables;
import java.util.function.Consumer;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.rigs.NetworkRoute;

public class LoginIcomRadioDialog extends Dialog {
    private final NetworkRoute route;
    private final Consumer<NetworkRoute> connect;
    private EditText inputIcomAddressEdit;
    private EditText inputIcomPortEdit;
    private EditText inputIcomUserNameEdit;
    private EditText inputIcomPasswordEdit;
    private Button icomLoginButton;
    private boolean passVisible = false;


    public LoginIcomRadioDialog(@NonNull Context context, NetworkRoute route,
                                Consumer<NetworkRoute> connect) {
        super(context);
        this.connect = connect;
        this.route = route;
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.login_icom_dialog_layout);
        inputIcomAddressEdit = (EditText) findViewById(R.id.inputIcomAddressEdit);
        inputIcomPortEdit = (EditText) findViewById(R.id.inputIcomPortEdit);
        inputIcomUserNameEdit = (EditText) findViewById(R.id.inputIcomUserNameEdit);
        inputIcomPasswordEdit = (EditText) findViewById(R.id.inputIcomPasswordEdit);
        icomLoginButton = (Button) findViewById(R.id.icomLoginButton);
        ImageButton showPassImageButton = (ImageButton) findViewById(R.id.showPassImageButton);

        inputIcomAddressEdit.setText(preferences().icomIp);
        inputIcomPortEdit.setText(String.valueOf(preferences().icomUdpPort));
        inputIcomUserNameEdit.setText(preferences().icomUserName);
        inputIcomPasswordEdit.setText(preferences().icomPassword);
        checkInput();
        android.widget.TextView help = findViewById(R.id.selectIcomHelpMessage);
        if (route == NetworkRoute.XIEGU) help.setText(R.string.login_xiegu_help);
        icomLoginButton.setOnClickListener(view -> {
            if (route != NetworkRoute.forProfile(preferences().connectMode, preferences().instructionSet)) {
                help.setText(R.string.network_selection_changed);
                return;
            }
            connect.accept(route);
            int message = route == NetworkRoute.XIEGU ? R.string.connect_xiegu_ip : R.string.connect_icom_ip;
            ToastMessage.show(getContext().getString(message, preferences().icomIp));
            dismiss();
        });

        inputIcomAddressEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void afterTextChanged(Editable editable) {
                checkInput();
                settings().setIcomIp(inputIcomAddressEdit.getText().toString().trim());
            }
        });

        inputIcomPortEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void afterTextChanged(Editable editable) {
                checkInput();
                if (GeneralVariables.isInteger(inputIcomPortEdit.getText().toString().trim())) {
                    settings().setIcomUdpPort(Integer.parseInt(inputIcomPortEdit.getText().toString().trim()));
                }
            }
        });
        inputIcomUserNameEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void afterTextChanged(Editable editable) {
                checkInput();
                settings().setIcomUserName(inputIcomUserNameEdit.getText().toString().trim());
            }
        });
        inputIcomPasswordEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {

            }

            @Override
            public void afterTextChanged(Editable editable) {
                checkInput();
                settings().setIcomPassword(inputIcomPasswordEdit.getText().toString());
            }
        });

        showPassImageButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                passVisible = !passVisible;
                if (passVisible) {
                    inputIcomPasswordEdit.setTransformationMethod(
                            HideReturnsTransformationMethod.getInstance());
                } else {
                    inputIcomPasswordEdit.setTransformationMethod(
                            PasswordTransformationMethod.getInstance());
                }
            }
        });
    }


    public void checkInput() {
        icomLoginButton.setEnabled(!inputIcomAddressEdit.getText().toString().isEmpty()
                && !inputIcomPortEdit.getText().toString().isEmpty()
                && !inputIcomUserNameEdit.getText().toString().isEmpty()
                && !inputIcomPasswordEdit.getText().toString().isEmpty()
                && GeneralVariables.isInteger(inputIcomPortEdit.getText().toString().trim())
        );
    }

    @Override
    public void show() {
        super.show();
        WindowManager.LayoutParams params = getWindow().getAttributes();
        //Dialog size: 60% of the screen
        int height = getWindow().getWindowManager().getDefaultDisplay().getHeight();
        int width = getWindow().getWindowManager().getDefaultDisplay().getWidth();
//        params.height = (int) (height * 0.6);
        if (width > height) {
            params.width = (int) (width * 0.6);
            //params.height = (int) (height * 0.6);
        } else {
            params.width = (int) (width * 0.8);
            //params.height = (int) (height * 0.5);
        }
        getWindow().setAttributes(params);
    }


}
