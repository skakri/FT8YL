package radio.yl3ask.ft8yl.ui;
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
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.rigs.NetworkRoute;

public class LoginIcomRadioDialog extends Dialog {
    private final NetworkRoute route;
    private final Consumer<NetworkRoute> connect;
    private final BiConsumer<String, String> save;
    private EditText inputIcomAddressEdit;
    private EditText inputIcomPortEdit;
    private EditText inputIcomUserNameEdit;
    private EditText inputIcomPasswordEdit;
    private Button icomLoginButton;
    private boolean passVisible = false;


    public LoginIcomRadioDialog(@NonNull Context context, NetworkRoute route,
                                Consumer<NetworkRoute> connect, BiConsumer<String, String> save) {
        super(context);
        this.connect = connect;
        this.save = save;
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

        inputIcomAddressEdit.setText(GeneralVariables.icomIp);
        inputIcomPortEdit.setText(String.valueOf(GeneralVariables.icomUdpPort));
        inputIcomUserNameEdit.setText(GeneralVariables.icomUserName);
        inputIcomPasswordEdit.setText(GeneralVariables.icomPassword);
        checkInput();
        android.widget.TextView help = findViewById(R.id.selectIcomHelpMessage);
        if (route == NetworkRoute.LEGACY_ICOM) help.setText(R.string.login_legacy_icom_help);
        if (route == NetworkRoute.XIEGU) help.setText(R.string.login_xiegu_help);
        icomLoginButton.setOnClickListener(view -> {
            if (route != NetworkRoute.forProfile(GeneralVariables.connectMode, GeneralVariables.instructionSet)) {
                help.setText(R.string.network_selection_changed);
                return;
            }
            connect.accept(route);
            int message = route == NetworkRoute.XIEGU ? R.string.connect_xiegu_ip : R.string.connect_icom_ip;
            ToastMessage.show(getContext().getString(message, GeneralVariables.icomIp));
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
                GeneralVariables.icomIp = inputIcomAddressEdit.getText().toString().trim();
                save.accept("icomIp", inputIcomAddressEdit.getText().toString().trim());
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
                    save.accept("icomPort", inputIcomPortEdit.getText().toString().trim());
                    GeneralVariables.icomUdpPort = Integer.parseInt(inputIcomPortEdit.getText().toString().trim());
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
                save.accept("icomUserName", inputIcomUserNameEdit.getText().toString().trim());
                GeneralVariables.icomUserName = inputIcomUserNameEdit.getText().toString().trim();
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
                save.accept("icomPassword", inputIcomPasswordEdit.getText().toString());
                GeneralVariables.icomPassword = inputIcomPasswordEdit.getText().toString();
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
