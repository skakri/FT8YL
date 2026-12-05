package radio.yl3ask.ft8yl.ft8transmit;
/**
 * 发射结束后的回调
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.log.QSLRecord;

public interface OnTransmitSuccess {
    void doAfterTransmit(QSLRecord qslRecord);
}
