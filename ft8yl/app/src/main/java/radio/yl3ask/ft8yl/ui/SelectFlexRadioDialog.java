package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.flex.FlexRadio;
import radio.yl3ask.ft8yl.flex.FlexRadioFactory;

final class SelectFlexRadioDialog extends NetworkRadioDialog<FlexRadio> {
    private final MainViewModel model;

    SelectFlexRadioDialog(Context context, MainViewModel model) {
        super(context, FlexRadioFactory.getInstance(), R.string.pl_select_flex_radio, R.drawable.lucide_radio_receiver_large);
        this.model = model;
    }

    @Override String name(FlexRadio radio) { return radio.getModel(); }
    @Override String address(FlexRadio radio) { return radio.getIp(); }
    @Override String identifier(FlexRadio radio) { return radio.getSerial(); }
    @Override boolean offline(FlexRadio radio) { return radio.isInvalidNow(); }

    @Override FlexRadio manual(String address) {
        FlexRadio radio = new FlexRadio();
        radio.setIp(address);
        radio.setModel("FlexRadio");
        return radio;
    }

    @Override void connect(FlexRadio radio) {
        ToastMessage.show(getContext().getString(R.string.connect_flex_ip, address(radio)));
        model.connectFlexRadioRig(getContext().getApplicationContext(), radio);
    }
}
