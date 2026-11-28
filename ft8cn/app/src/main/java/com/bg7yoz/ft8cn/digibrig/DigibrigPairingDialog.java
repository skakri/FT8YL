package com.bg7yoz.ft8cn.digibrig;

import android.app.Dialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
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

/** Imports the router's public certificate and token without persisting either file. */
public final class DigibrigPairingDialog extends DialogFragment {
    public interface Listener {
        void onDigibrigPairing(String address, PairingMaterial material);
        void onDigibrigPairingCancelled();
    }

    private Uri certificateUri;
    private Uri tokenUri;
    private TextView certificateLabel;
    private TextView tokenLabel;
    private TextView status;
    private EditText address;
    private Spinner discovered;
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
        certificateLabel.setText(certificateUri == null ? "Certificate not selected" : "Certificate selected");
        layout.addView(certificateLabel);
        Button certButton = new Button(requireContext());
        certButton.setText("Choose router certificate");
        certButton.setOnClickListener(view -> selectCertificate.launch(new String[]{"*/*"}));
        layout.addView(certButton);
        tokenLabel = new TextView(requireContext());
        tokenLabel.setText(tokenUri == null ? "Token not selected" : "Token selected");
        layout.addView(tokenLabel);
        Button tokenButton = new Button(requireContext());
        tokenButton.setText("Choose router token");
        tokenButton.setOnClickListener(view -> selectToken.launch(new String[]{"*/*"}));
        layout.addView(tokenButton);

        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle("Connect to Digibrig")
                .setView(layout).setNegativeButton(android.R.string.cancel, (d, which) -> { })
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
    }

    private void submit(AlertDialog dialog) {
        String typed = address.getText().toString().trim();
        String endpoint = !typed.isEmpty() ? typed : (String) discovered.getSelectedItem();
        if (endpoint == null || endpoint.isEmpty() || certificateUri == null || tokenUri == null) {
            status.setText("Select an address, certificate, and token.");
            return;
        }
        Uri cert = certificateUri;
        Uri token = tokenUri;
        Button connect = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        connect.setEnabled(false);
        android.content.Context app = requireContext().getApplicationContext();
        new Thread(() -> {
            try (InputStream certInput = app.getContentResolver().openInputStream(cert);
                 InputStream tokenInput = app.getContentResolver().openInputStream(token)) {
                if (certInput == null || tokenInput == null) throw new IOException("Cannot open pairing files");
                PairingMaterial material = PairingMaterial.read(certInput, tokenInput);
                android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
                main.post(() -> {
                    if (!isAdded()) return;
                    completed = true;
                    ((Listener) getParentFragment()).onDigibrigPairing(endpoint, material);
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
