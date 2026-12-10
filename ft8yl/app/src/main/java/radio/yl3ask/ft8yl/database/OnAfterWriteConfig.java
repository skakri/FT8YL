package radio.yl3ask.ft8yl.database;

/**
 * Callback after saving the config
 * @author BGY70Z
 * @date 2023-03-20
 */
public interface OnAfterWriteConfig {
    void doOnAfterWriteConfig(boolean writeDone);
}
