package radio.yl3ask.ft8yl.ft8listener;

import radio.yl3ask.ft8yl.Ft8Message;

import java.util.ArrayList;

/**
 * Receives notifications when listening starts and after a decode completes.
 *
 * @author BGY70Z
 */
public interface OnFt8Listen {
    /**
     * 当开始监听时触发的事件
     * @param utc 当前的UTC时间
     */
    void beforeListen(long utc);

    /** Temporary receive rows for the decode list. An empty list clears them. */
    default void onEarlyDecode(ArrayList<Ft8Message> messages) {}

    /**
     *当解码结束后触发的事件
     * @param utc 当前周期的UTC时间
     * @param time_sec 此次平均的偏移时间（秒）
     * @param sequential 当前的时序
     * @param messages 消息列表
     */
    void afterDecode(long utc,float time_sec,int sequential, ArrayList<Ft8Message> messages,boolean isDeep);
}
