package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import java.util.List;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.RadioDiscovery;

abstract class NetworkRadioDialog<T> extends DeviceSelectionDialog {
    private final RadioDiscovery<T> discovery;
    private final int title, icon;
    private RecyclerView list;
    private List<T> radios = Collections.emptyList();

    NetworkRadioDialog(Context context, RadioDiscovery<T> discovery, int title, int icon) {
        super(context);
        this.discovery = discovery;
        this.title = title;
        this.icon = icon;
    }

    abstract String name(T radio);
    abstract String address(T radio);
    abstract String identifier(T radio);
    abstract boolean offline(T radio);
    abstract T manual(String address);
    abstract void connect(T radio);

    private void select(T radio) {
        connect(radio);
        dismiss();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.select_network_radio);
        ((TextView) findViewById(R.id.selectFlexHelpMessage)).setText(title);
        list = findViewById(R.id.flexRadioListRecyclerView);
        configureList(list, findViewById(R.id.flexRadioScrollUpImageView), findViewById(R.id.flexRadioScrollDownImageView));
        EditText ip = findViewById(R.id.inputFlexAddressEdit);
        View connect = findViewById(R.id.connectFlexImageButton);
        connect.setEnabled(false);
        connect.setOnClickListener(v -> select(manual(ip.getText().toString().trim())));
        ip.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable value) {
                connect.setEnabled(!value.toString().trim().isEmpty());
            }
        });
        list.setAdapter(new RecyclerView.Adapter<Row>() {
            @Override public int getItemCount() { return radios.size(); }
            @Override public Row onCreateViewHolder(ViewGroup parent, int type) {
                return new Row(LayoutInflater.from(parent.getContext()).inflate(R.layout.network_radio_item, parent, false));
            }
            @Override public void onBindViewHolder(Row row, int position) {
                T radio = radios.get(position);
                row.name.setText(name(radio));
                row.ip.setText(address(radio));
                row.id.setText(identifier(radio));
                row.icon.setImageResource(icon);
                row.itemView.setOnClickListener(v -> select(radio));
            }
        });
    }

    private final Runnable expire = new Runnable() {
        @Override public void run() {
            discovery.expire(NetworkRadioDialog.this::offline);
            list.postDelayed(this, 1000);
        }
    };

    @Override protected void onStart() {
        super.onStart();
        expire.run();
        StateFlows.observe(this, discovery.radios, snapshot -> {
            radios = snapshot;
            list.getAdapter().notifyDataSetChanged();
        });
    }

    @Override protected void onStop() {
        list.removeCallbacks(expire);
        super.onStop();
    }

    private static final class Row extends RecyclerView.ViewHolder {
        final TextView name, ip, id;
        final ImageView icon;
        Row(View view) {
            super(view);
            name = view.findViewById(R.id.flexRadioNameTextView);
            ip = view.findViewById(R.id.flexRadioIpTextView);
            id = view.findViewById(R.id.flexRadioSerialNumTextView);
            icon = view.findViewById(R.id.flexImageView);
        }
    }
}
