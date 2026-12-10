package radio.yl3ask.ft8yl.log;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.timer.UtcTimer;

import java.util.ArrayList;
import java.util.HashSet;

/**
 * Computes and handles QSO records from SWL messages.
 * Method: split the 6 stages of an FT8 QSO into 3 parts:
 * 1.CQ C1 grid
 * 2.C1 C2 grid
 * ---------part 1---
 * 3.C2 C1 report
 * 4.C1 C2 r-report
 * --------part 2----
 * 5.C2 C1 RR73(RRR)
 * 6.C1 C2 73
 * --------part 3----
 * <p>
 * A basic QSO needs its own end point (part 3) and both sides' signal reports (checked in part 2); grid reports are optional (part 1)
 * Use RR73, RRR and 73 as checkpoints, then match parts 1 and 2 above
 * qsoList holds the from/to pairs already logged, so each QSO is recorded once.
 * C1/C2 order matters: it maps to the station_callsign and call fields.
 *
 * @author BG7YOZ
 * @date 2023-03-07
 */
public class SWLQsoList {
    private static final String TAG = "SWLQsoList";
    // Logged QSOs keyed on "station_callsign call", to avoid duplicates.
    private final HashSet<String> qsoList = new HashSet<>();

    public SWLQsoList() {
    }

    /**
     * Check for QSO messages
     *
     * @param newMessages   new FT8 messages
     * @param allMessages   all FT8 messages
     * @param onFoundSwlQso callback when a QSO is found
     */
    public void findSwlQso(ArrayList<Ft8Message> newMessages, ArrayList<Ft8Message> allMessages
            , OnFoundSwlQso onFoundSwlQso) {
        for (int i = 0; i < newMessages.size(); i++) {
            Ft8Message msg = newMessages.get(i);
            if (msg.inMyCall()) continue;//skip messages involving my own callsign

            if (GeneralVariables.checkFun4_5(msg.extraInfo)//end markers RRR, RR73, 73
                    && !qsoList.contains(msg.callsignFrom + " " + msg.callsignTo)) {// not logged yet

                QSLRecord qslRecord = new QSLRecord(msg);

                if (checkPart2(allMessages, qslRecord)) {//look for both sides' signal reports; a basic QSO must have both

                    checkPart1(allMessages, qslRecord);//look for both sides' grid reports and update time_on

                    if (onFoundSwlQso != null) {//fire the callback, used to record to the database
                        qsoList.add(msg.callsignFrom + " " + msg.callsignTo);// remember the logged QSO
                        onFoundSwlQso.doFound(qslRecord);//fire the QSO-found action
                    }
                }
            }
        }
    }

    /**
     * Check whether part 2 exists, and store the signal reports in the QSLRecord
     *
     * @param allMessages message list
     * @param record      QSLRecord
     * @return not found: 0, found: 2
     */
    private boolean checkPart2(ArrayList<Ft8Message> allMessages, QSLRecord record) {
        boolean foundFromReport = false;
        boolean foundToReport = false;
        long time_on = System.currentTimeMillis();//start with the current time as the earliest
        for (int i = allMessages.size() - 1; i >= 0; i--) {
            Ft8Message msg = allMessages.get(i);
            //if (msg.callsignFrom.equals(record.getMyCallsign())
            if (GeneralVariables.checkIsMyCallsign(msg.callsignFrom)
                    && msg.callsignTo.equals(record.getToCallsign())
                    && !foundFromReport) {//signal report sent by callsignFrom
                int report = GeneralVariables.checkFun2_3(msg.extraInfo);

                if (time_on > msg.utcTime) time_on = msg.utcTime;//take the earliest time
                if (report != -100) {
                    record.setSendReport(report);
                    foundFromReport = true;
                }
            }

            if (msg.callsignFrom.equals(record.getToCallsign())
                    //&& msg.callsignTo.equals(record.getMyCallsign())
                    && GeneralVariables.checkIsMyCallsign(msg.callsignTo)
                    && !foundToReport) {//signal report sent by callsignTo
                int report = GeneralVariables.checkFun2_3(msg.extraInfo);
                if (time_on > msg.utcTime) time_on = msg.utcTime;//take the earliest time
                if (report != -100) {
                    record.setReceivedReport(report);
                    foundToReport = true;
                }
            }
            if (foundToReport && foundFromReport) {//both sides' reports found, exit the loop
                record.setQso_date(UtcTimer.getYYYYMMDD(time_on));
                record.setTime_on(UtcTimer.getTimeHHMMSS(time_on));
                break;
            }
        }
        return foundToReport && foundFromReport;//only a QSO if both sides' reports are present
    }

    /**
     * Check whether part 1 exists, and store the grid reports in the QSLRecord
     *
     * @param allMessages message list
     * @param record      QSLRecord
     */
    private void checkPart1(ArrayList<Ft8Message> allMessages, QSLRecord record) {
        boolean foundFromGrid = false;
        boolean foundToGrid = false;
        long time_on = System.currentTimeMillis();//start with the current time as the earliest
        for (int i = allMessages.size() - 1; i >= 0; i--) {
            Ft8Message msg = allMessages.get(i);
            if (!foundFromGrid
                    //&& msg.callsignFrom.equals(record.getMyCallsign())
                    && GeneralVariables.checkIsMyCallsign(msg.callsignFrom)
                    && (msg.callsignTo.equals(record.getToCallsign()) || msg.checkIsCQ())) {//callsignFrom's grid report

                if (GeneralVariables.checkFun1_6(msg.extraInfo)) {
                    record.setMyMaidenGrid(msg.extraInfo.trim());
                    foundFromGrid = true;
                }
                if (time_on > msg.utcTime) time_on = msg.utcTime;//take the earliest time
            }

            if (!foundToGrid
                    && msg.callsignFrom.equals(record.getToCallsign())
                    //&& (msg.callsignTo.equals(record.getMyCallsign())
                    && (GeneralVariables.checkIsMyCallsign(msg.callsignTo)
                    || msg.checkIsCQ())) {//callsignTo's grid report
                if (GeneralVariables.checkFun1_6(msg.extraInfo)) {
                    record.setToMaidenGrid(msg.extraInfo.trim());
                    foundToGrid = true;
                }
                if (time_on > msg.utcTime) time_on = msg.utcTime;//take the earliest time
            }
            if (foundToGrid && foundFromGrid) {//both sides' grids found, exit the loop
                break;
            }
        }

        if (foundFromGrid || foundToGrid) {//grid report found in at least one direction
            record.setQso_date(UtcTimer.getYYYYMMDD(time_on));
            record.setTime_on(UtcTimer.getTimeHHMMSS(time_on));
        }
    }

    public interface OnFoundSwlQso {
        void doFound(QSLRecord record);
    }
}
