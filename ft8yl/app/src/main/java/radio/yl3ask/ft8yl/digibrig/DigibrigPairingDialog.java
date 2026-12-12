package radio.yl3ask.ft8yl.digibrig;

import android.app.Dialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import radio.yl3ask.ft8yl.R;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;

/** Imports the router's public certificate and token without persisting either file. */
public final class DigibrigPairingDialog extends DialogFragment {
    public interface Listener {
        void onDigibrigPairing(String address, PairingMaterial material, int modelId);
        void onDigibrigPairingCancelled();
    }

    private Uri certificateUri;
    private Uri tokenUri;
    private TextView certificateLabel;
    private TextView tokenLabel;
    private TextView status;
    private EditText address;
    private Spinner discovered;
    private Spinner radioModel;
    private CheckBox digitalMode, g90Acc;
    private List<HamlibModels.Model> models;
    private ArrayAdapter<String> addresses;
    private DigibrigDiscovery discovery;
    private boolean completed;

    private final ActivityResultLauncher<String[]> selectCertificate = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                certificateUri = uri;
                if (certificateLabel != null) certificateLabel.setText(uri == null ? "Certificate not selected" : "Certificate selected");
            });
    private final ActivityResultLauncher<String[]> selectToken = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                tokenUri = uri;
                if (tokenLabel != null) tokenLabel.setText(uri == null ? "Token not selected" : "Token selected");
            });

    @NonNull @Override public Dialog onCreateDialog(@Nullable Bundle savedState) {
        if (!(getParentFragment() instanceof Listener)) {
            throw new IllegalStateException("Parent fragment must handle Digibrig pairing");
        }
        if (savedState != null) {
            certificateUri = savedState.getParcelable("certificate");
            tokenUri = savedState.getParcelable("token");
        }
        LinearLayout layout = new LinearLayout(requireContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad / 2, pad, 0);
        TextView radioLabel = new TextView(requireContext());
        radioLabel.setText("Radio model (Hamlib)");
        layout.addView(radioLabel);
        radioModel = new Spinner(requireContext());
        models = HamlibModels.list();
        ArrayList<String> modelLabels = new ArrayList<>();
        modelLabels.add("Select a radio model");
        for (HamlibModels.Model model : models) modelLabels.add(model.toString());
        ArrayAdapter<String> modelAdapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_dropdown_item, modelLabels);
        radioModel.setAdapter(modelAdapter);
        int savedModel = requireContext().getSharedPreferences(HamlibModels.PREFERENCES, 0)
                .getInt(HamlibModels.MODEL_ID, 0);
        if (savedState != null) savedModel = savedState.getInt(HamlibModels.MODEL_ID, savedModel);
        HamlibModels.Model selectedModel = HamlibModels.byId(models, savedModel);
        if (selectedModel != null) radioModel.setSelection(models.indexOf(selectedModel) + 1);
        layout.addView(radioModel);
        g90Acc = new CheckBox(requireContext());
        g90Acc.setText(R.string.g90_acc_compatibility);
        boolean savedAcc = requireContext().getSharedPreferences(HamlibModels.PREFERENCES, 0)
                .getBoolean(HamlibModels.G90_ACC, false);
        g90Acc.setChecked(savedState == null ? savedAcc : savedState.getBoolean(HamlibModels.G90_ACC, savedAcc));
        g90Acc.setVisibility(selectedModel != null && selectedModel.isG90() ? View.VISIBLE : View.GONE);
        layout.addView(g90Acc);
        radioModel.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                g90Acc.setVisibility(position > 0 && models.get(position - 1).isG90() ? View.VISIBLE : View.GONE);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {
                g90Acc.setVisibility(View.GONE);
            }
        });
        digitalMode = new CheckBox(requireContext());
        digitalMode.setText("Use USB data mode");
        digitalMode.setChecked(requireContext().getSharedPreferences(HamlibModels.PREFERENCES, 0)
                .getBoolean(HamlibModels.DIGITAL_MODE, true));
        layout.addView(digitalMode);
        status = new TextView(requireContext());
        status.setText("Searching for Digibrig on the LAN…");
        layout.addView(status);
        discovered = new Spinner(requireContext());
        addresses = new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item);
        discovered.setAdapter(addresses);
        discovered.setVisibility(View.GONE);
        layout.addView(discovered);
        address = new EditText(requireContext());
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("IP address:port (optional if discovered)");
        layout.addView(address);
        certificateLabel = new TextView(requireContext());
        certificateLabel.setText(certificateUri == null ? "Certificate: use saved pairing if available" : "Certificate selected");
        layout.addView(certificateLabel);
        Button certButton = new Button(requireContext());
        certButton.setText("Choose router certificate");
        certButton.setOnClickListener(view -> selectCertificate.launch(new String[]{"*/*"}));
        layout.addView(certButton);
        tokenLabel = new TextView(requireContext());
        tokenLabel.setText(tokenUri == null ? "Token: use saved pairing if available" : "Token selected");
        layout.addView(tokenLabel);
        Button tokenButton = new Button(requireContext());
        tokenButton.setText("Choose router token");
        tokenButton.setOnClickListener(view -> selectToken.launch(new String[]{"*/*"}));
        layout.addView(tokenButton);

        android.widget.ScrollView scroll = new android.widget.ScrollView(requireContext());
        scroll.addView(layout);
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle("Connect to Digibrig")
                .setView(scroll).setNegativeButton(android.R.string.cancel, (d, which) -> { })
                .setPositiveButton("Connect", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> submit(dialog)));
        return dialog;
    }

    @Override public void onStart() {
        super.onStart();
        discovery = new DigibrigDiscovery(requireContext(), new DigibrigDiscovery.Listener() {
            @Override public void onFound(String[] found) {
                if (!isAdded()) return;
                addresses.clear();
                addresses.addAll(Arrays.asList(found));
                discovered.setVisibility(found.length == 0 ? View.GONE : View.VISIBLE);
                status.setText(found.length == 0 ? "No Digibrig found; enter an address." : "Router found. Choose its certificate and token, then tap Connect.");
            }
            @Override public void onError(String message) {
                if (isAdded()) status.setText("No Digibrig found; enter an address.");
            }
        });
        discovery.start();
    }

    @Override public void onDismiss(@NonNull android.content.DialogInterface dialog) {
        super.onDismiss(dialog);
        if (!completed && getParentFragment() instanceof Listener) {
            ((Listener) getParentFragment()).onDigibrigPairingCancelled();
        }
    }

    @Override public void onStop() {
        if (discovery != null) discovery.close();
        discovery = null;
        super.onStop();
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putParcelable("certificate", certificateUri);
        out.putParcelable("token", tokenUri);
        out.putBoolean(HamlibModels.G90_ACC, g90Acc.isChecked());
        int index = radioModel.getSelectedItemPosition() - 1;
        out.putInt(HamlibModels.MODEL_ID, index < 0 ? 0 : models.get(index).id);
    }

    private void submit(AlertDialog dialog) {
        int modelIndex = radioModel.getSelectedItemPosition() - 1;
        if (modelIndex < 0 || modelIndex >= models.size()) {
            status.setText("Select a Hamlib radio model.");
            return;
        }
        final int modelId = models.get(modelIndex).id;
        final boolean isG90 = models.get(modelIndex).isG90();
        final boolean compatibility = g90Acc.isChecked();
        final boolean useDigitalMode = digitalMode.isChecked();
        String typed = address.getText().toString().trim();
        String discoveredAddress = (String) discovered.getSelectedItem();
        if ((certificateUri == null) != (tokenUri == null)) {
            status.setText("Select both a certificate and token, or use the saved pairing.");
            return;
        }
        Uri cert = certificateUri;
        Uri token = tokenUri;
        Button connect = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        connect.setEnabled(false);
        android.content.Context app = requireContext().getApplicationContext();
        new Thread(() -> {
            try {
                PairingStore.SavedPairing saved = cert == null ? new PairingStore(app).load() : null;
                final PairingMaterial material;
                if (saved != null) {
                    material = saved.material;
                } else if (cert != null) {
                    try (InputStream certInput = app.getContentResolver().openInputStream(cert);
                         InputStream tokenInput = app.getContentResolver().openInputStream(token)) {
                        if (certInput == null || tokenInput == null) throw new IOException("Cannot open pairing files");
                        material = PairingMaterial.read(certInput, tokenInput);
                    }
                } else {
                    throw new IOException("Select a certificate and token first");
                }
                final String endpoint = !typed.isEmpty() ? typed :
                        discoveredAddress != null && !discoveredAddress.isEmpty() ? discoveredAddress :
                                saved != null ? saved.address : "";
                if (endpoint.isEmpty()) throw new IOException("Select a router or enter an address");
                android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
                main.post(() -> {
                    if (!isAdded()) return;
                    android.content.SharedPreferences.Editor config = app.getSharedPreferences(HamlibModels.PREFERENCES, 0).edit();
                    if (isG90) config.putBoolean(HamlibModels.G90_ACC, compatibility);
                    config.putBoolean(HamlibModels.DIGITAL_MODE, useDigitalMode).apply();
                    completed = true;
                    ((Listener) getParentFragment()).onDigibrigPairing(endpoint, material, modelId);
                    dismiss();
                });
            } catch (IOException | SecurityException error) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    if (!isAdded()) return;
                    status.setText("Could not read pairing files: " + error.getMessage());
                    connect.setEnabled(true);
                });
            }
        }, "digibrig-pairing").start();
    }
}
