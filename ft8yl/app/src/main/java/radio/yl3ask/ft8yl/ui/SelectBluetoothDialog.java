package radio.yl3ask.ft8yl.ui;
/**
 * Bluetooth device selection dialog.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import radio.yl3ask.ft8yl.bluetooth.BluetoothAccess;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.bluetooth.BluetoothConstants;

import java.util.ArrayList;

public class SelectBluetoothDialog extends DeviceSelectionDialog {
    private static final class BluetoothDeviceInfo {
        final BluetoothDevice device;
        final String name;
        final String address;
        final boolean isSPP;
        final boolean isHeadSet;

        @SuppressLint("MissingPermission")
        BluetoothDeviceInfo(BluetoothDevice device) {
            this.device = device;
            String label = device.getName();
            address = device.getAddress();
            name = label == null ? address : label;
            isSPP = BluetoothConstants.checkIsSpp(device);
            isHeadSet = BluetoothConstants.checkIsHeadSet(device);
        }
    }

	// Callback with the selected device
    public interface OnBluetoothSelectedListener {
        void onBluetoothSelected(String selectedDevice);
    }
	private OnBluetoothSelectedListener listener;
    private MainViewModel mainViewModel;
    private final ArrayList<BluetoothDeviceInfo> devices = new ArrayList<>();
    private RecyclerView devicesRecyclerView;
    private BluetoothDevicesAdapter blueToothListAdapter;

    private ImageView upImage;
    private ImageView downImage;


    public SelectBluetoothDialog(@NonNull Context context, MainViewModel mainViewModel, OnBluetoothSelectedListener listener) {
        super(context);
        this.mainViewModel = mainViewModel;
		this.listener = listener;

    }



    @SuppressLint({"MissingPermission", "NotifyDataSetChanged"})
    @Override public void show() {
        devices.clear();
        try {
            for (BluetoothDevice device : BluetoothAccess.requireAdapter(getContext()).getBondedDevices()) {
                BluetoothDeviceInfo info = new BluetoothDeviceInfo(device);
                if (info.isSPP) devices.add(0, info);
                else if (info.isHeadSet) devices.add(info);
            }
        } catch (SecurityException | IllegalStateException unavailable) {
            ToastMessage.show(unavailable.getMessage());
            return;
        }
        if (blueToothListAdapter != null) blueToothListAdapter.notifyDataSetChanged();
        super.show();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.select_bluetooth_dialog_layout);
        devicesRecyclerView = (RecyclerView) findViewById(R.id.bluetoothListRecyclerView);
        blueToothListAdapter = new BluetoothDevicesAdapter();
        devicesRecyclerView.setAdapter(blueToothListAdapter);
        upImage=(ImageView) findViewById(R.id.bluetoothScrollUpImageView);
        downImage=(ImageView)findViewById(R.id.bluetoothScrollDownImageView);

        configureList(devicesRecyclerView, upImage, downImage);
    }

    class BluetoothDevicesAdapter extends RecyclerView.Adapter<BluetoothDevicesAdapter.BluetoothHolder> {

        @NonNull
        @Override
        public BluetoothHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater layoutInflater = LayoutInflater.from(parent.getContext());
            View view = layoutInflater.inflate(R.layout.bluetooth_device_list_item, parent, false);
            final BluetoothDevicesAdapter.BluetoothHolder holder = new BluetoothDevicesAdapter.BluetoothHolder(view);
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull BluetoothHolder holder, int position) {
            holder.device = devices.get(position);
            holder.bluetoothNameTextView.setText(holder.device.name);
            if (holder.device.isSPP){
                holder.bluetoothNameTextView.setTextColor(getContext().getResources().getColor(
                        R.color.bluetooth_device_enable_color));
            }else {
                holder.bluetoothNameTextView.setTextColor(getContext().getResources().getColor(
                        R.color.bluetooth_device_disable_color));
            }
            if (holder.device.isHeadSet){
                holder.headsetImageView.setVisibility(View.VISIBLE);
            }else {
                holder.headsetImageView.setVisibility(View.GONE);
            }
            if (holder.device.isSPP){
                holder.sppDeviceImageView.setVisibility(View.VISIBLE);
            }else {
                holder.sppDeviceImageView.setVisibility(View.GONE);
            }
            holder.bluetoothAddressTextView.setText(holder.device.address);

            holder.bluetoothListConstraintLayout.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (!mainViewModel.connectBluetoothRig(getContext(), holder.device.device)) return;
                    ToastMessage.show(String.format(GeneralVariables.getStringFromResource(
                            R.string.select_bluetooth_device), holder.device.name));
                    if (listener != null) listener.onBluetoothSelected(holder.device.name);
                    dismiss();
                }
            });
        }

        @Override
        public int getItemCount() {
            return devices.size();
        }

        class BluetoothHolder extends RecyclerView.ViewHolder {
            public BluetoothDeviceInfo device;
            TextView bluetoothNameTextView, bluetoothAddressTextView;
            ConstraintLayout bluetoothListConstraintLayout;
            ImageView headsetImageView,sppDeviceImageView;
            public BluetoothHolder(@NonNull View itemView) {
                super(itemView);
                bluetoothNameTextView = itemView.findViewById(R.id.bluetoothNameTextView);
                bluetoothAddressTextView = itemView.findViewById(R.id.bluetoothAddressTextView);
                bluetoothListConstraintLayout = itemView.findViewById(R.id.bluetoothListConstraintLayout);
                headsetImageView = itemView.findViewById(R.id.headsetImageView);
                sppDeviceImageView = itemView.findViewById(R.id.sppDeviceImageView);
            }
        }
    }

}
