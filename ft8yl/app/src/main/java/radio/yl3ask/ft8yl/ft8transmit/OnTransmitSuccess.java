package radio.yl3ask.ft8yl.ft8transmit;
/**
 * Callback after transmission ends
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.log.QSLRecord;

public interface OnTransmitSuccess {
    void doAfterTransmit(QSLRecord qslRecord);
}
