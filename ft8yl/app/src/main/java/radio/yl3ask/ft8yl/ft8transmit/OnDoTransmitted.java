package radio.yl3ask.ft8yl.ft8transmit;
/**
 * 发射的回调
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.Ft8Message;

public interface OnDoTransmitted {
    void onBeforeTransmit(Ft8Message message,int functionOder);
    void onAfterTransmit(Ft8Message message, int functionOder);
    void onTransmitByWifi(Ft8Message message);
    void onPrestageDigibrig(long receiveHz, int audioHz);
    default boolean validatesTransmitRf() { return false; }
    radio.yl3ask.ft8yl.radio.RadioController.Plan onPrepareLocalTransmit(long receiveHz, float audioHz) throws java.io.IOException;
    radio.yl3ask.ft8yl.radio.RadioController.Plan onPrepareDigibrigTransmit(long receiveHz, int audioHz) throws java.io.IOException;
    void onTransmitDigibrig(float[] samples, int pttDelayMillis, radio.yl3ask.ft8yl.radio.RadioController.Plan plan,
                                   java.util.function.IntConsumer progress) throws java.io.IOException;

    //2023-08-16 由DS1UFX提交修改（基于0.9版），增加(tr)uSDX audio over cat的支持。
    boolean supportTransmitOverCAT();
    void onTransmitOverCAT(Ft8Message message);
}
