package radio.yl3ask.ft8yl.database;

public interface AfterInsertQSLData {
    void doAfterInsert(boolean isInvalid,boolean isNewQSL);
}
