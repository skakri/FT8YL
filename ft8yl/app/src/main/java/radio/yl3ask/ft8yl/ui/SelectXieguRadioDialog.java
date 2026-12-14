package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.x6100.X6100Radio;
import radio.yl3ask.ft8yl.x6100.XieguRadioFactory;

final class SelectXieguRadioDialog extends NetworkRadioDialog<X6100Radio> {
    private final MainViewModel model;

    SelectXieguRadioDialog(Context context, MainViewModel model) {
        super(context, XieguRadioFactory.getInstance(), R.string.pl_select_xiegu_radio, R.drawable.lucide_radio_receiver);
        this.model = model;
    }

    @Override String name(X6100Radio radio) { return radio.getModelName(); }
    @Override String address(X6100Radio radio) { return radio.getRig_ip(); }
    @Override String identifier(X6100Radio radio) { return radio.getMac(); }
    @Override boolean offline(X6100Radio radio) { return radio.isInvalidNow(); }

    @Override X6100Radio manual(String address) {
        X6100Radio radio = new X6100Radio();
        radio.setRig_ip(address);
        radio.setModelName("Xiegu Rig");
        return radio;
    }

    @Override void connect(X6100Radio radio) {
        ToastMessage.show(getContext().getString(R.string.connect_xiegu_ip, address(radio)));
        model.connectXieguRadioRig(getContext().getApplicationContext(), radio);
    }
}
