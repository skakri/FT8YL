package radio.yl3ask.ft8yl.rigs;

import java.io.IOException;
import radio.yl3ask.ft8yl.digibrig.DigibrigConnector;

/** Router audio and the readiness gate held through the final CAT key request. */
public interface DigibrigLink {
    DigibrigConnector connector() throws IOException;
    void readInitialState();
    boolean isModeReady();
    interface ReadyOperation { void run() throws IOException; }
    void runIfModeReady(ReadyOperation operation) throws IOException;
}
