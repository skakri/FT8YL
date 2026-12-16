package radio.yl3ask.ft8yl.ft8transmit;

import radio.yl3ask.ft8yl.settings.Settings;
/**
 * Transmit callback
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.connector.AudioDelivery;
import radio.yl3ask.ft8yl.Ft8Message;

public interface OnDoTransmitted {
    void onBeforeTransmit(Ft8Message message,int functionOder);
    void onAfterTransmit(Ft8Message message, int functionOder);
    void onTransmitByWifi(Ft8Message message, AudioDelivery delivery);
    void onPrestageDigibrig(long receiveHz, int audioHz);
    default boolean validatesTransmitRf() { return false; }
    radio.yl3ask.ft8yl.radio.RadioController.Plan onPrepareLocalTransmit(long receiveHz, float audioHz) throws java.io.IOException;
    radio.yl3ask.ft8yl.radio.RadioController.Plan onPrepareDigibrigTransmit(long receiveHz, int audioHz) throws java.io.IOException;
    void onTransmitDigibrig(float[] samples, Settings slotSettings, radio.yl3ask.ft8yl.radio.RadioController.Plan plan,
                                   java.util.function.IntConsumer progress) throws java.io.IOException;
}
