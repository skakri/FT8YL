package radio.yl3ask.ft8yl.log;

import android.util.Log;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.timer.UtcTimer;

import java.util.HashMap;
import java.util.Objects;

/**
 * Records a successful QSO. Successful means all 6 FT8 messages were exchanged, not mutual confirmation.
 * isLotW_import: imported from outside, since the user may have worked stations with JTDX etc.; this lets those QSOs be imported into FT8CN
 * isLotW_QSL: confirmed by the platform.
 * isQSL: confirmed manually
 *
 * @author BGY70Z
 * @date 2023-03-20
 */
public class QSLRecord {
    private static final String TAG = "QSLRecord";
    public long id = -1;
    //private long startTime;//start time
    private String qso_date;
    private String time_on;
    private String qso_date_off;
    private String time_off;
    //private long endTime;//end time

    private final String myCallsign;//my callsign
    private String myMaidenGrid;//my grid
    private String toCallsign;//other station's callsign
    private String toMaidenGrid;//other station's grid
    private int sendReport;//report the other station received from me (the signal strength I send)
    private int receivedReport;//report I received from the other station (i.e. SNR)
    private String mode = "FT8";
    private String bandLength = "";
    private Long transmitRfHz;

    public Long getTransmitRfHz() { return transmitRfHz; }

    public QSLRecord withTransmitRfHz(Long hz) {
        transmitRfHz = hz;
        return this;
    }

    private long bandFreq;//transmit band
    private int wavFrequency;//transmit frequency
    private String comment;
    public boolean isQSL = false;//manually confirmed
    public boolean isLotW_import = false;//imported from outside; must be checked against the database to set
    public boolean isLotW_QSL = false;//confirmed via LoTW

    public boolean saved = false;//whether saved to the database

    public boolean isInvalid=false;//whether parsing failed
    public String errorMSG="";//error message if parsing failed

    /**
     * For SWL QSO records; an SWL QSO requires hearing both sides' signal reports
     *
     * @param msg FT8 message
     */
    public QSLRecord(Ft8Message msg) {
        this.qso_date_off = UtcTimer.getYYYYMMDD(msg.utcTime);
        this.time_off = UtcTimer.getTimeHHMMSS(msg.utcTime);
        this.myCallsign = msg.callsignFrom;
        this.toCallsign = msg.callsignTo;
        wavFrequency = Math.round(msg.freq_hz);
        sendReport = -100;
        receivedReport = -100;
        bandLength = BaseRigOperation.getMeterFromFreq(GeneralVariables.band);//get the wavelength
        bandFreq = GeneralVariables.band;
        comment = "SWL By FT8CN";
    }

    /**
     * Build a successful-QSO object
     *
     * @param startTime      start time
     * @param endTime        end time
     * @param myCallsign     my callsign
     * @param myMaidenGrid   my grid
     * @param toCallsign     other station's callsign
     * @param toMaidenGrid   other station's grid
     * @param sendReport     sent report
     * @param receivedReport received report
     * @param mode           mode, default FT8
     * @param bandFreq       carrier frequency
     * @param wavFrequency   audio frequency
     */
    public QSLRecord(long startTime, long endTime, String myCallsign, String myMaidenGrid
            , String toCallsign, String toMaidenGrid, int sendReport, int receivedReport
            , String mode, long bandFreq, int wavFrequency) {
        //this.startTime = startTime;
        this.qso_date = UtcTimer.getYYYYMMDD(startTime);
        this.time_on = UtcTimer.getTimeHHMMSS(startTime);
        this.qso_date_off = UtcTimer.getYYYYMMDD(endTime);
        this.time_off = UtcTimer.getTimeHHMMSS(endTime);
        this.myCallsign = myCallsign;
        this.myMaidenGrid = myMaidenGrid;
        this.toCallsign = toCallsign;
        this.toMaidenGrid = toMaidenGrid;
        this.sendReport = sendReport;
        this.receivedReport = receivedReport;
        this.mode = mode;
        this.bandLength = BaseRigOperation.getMeterFromFreq(bandFreq);//get the wavelength
        this.bandFreq = bandFreq; // frequency
        this.wavFrequency = wavFrequency;
        String distance = "";
        if (!myMaidenGrid.equals("") && !toMaidenGrid.equals("")) {
            distance = MaidenheadGrid.getDistStrEN(myMaidenGrid, toMaidenGrid);
        }
        this.comment =
                distance.equals("") ? String.format("QSO by %s",GeneralVariables.getStringFromResource(R.string.app_name) )
                        : String.format("Distance: %s, QSO by %s", distance,GeneralVariables.getStringFromResource(R.string.app_name));
    }

    public void update(QSLRecord record) {
        this.qso_date_off = record.qso_date_off;
        this.time_off = record.time_off;
        this.toMaidenGrid = record.toMaidenGrid;
        this.sendReport = record.sendReport;
        this.receivedReport = record.receivedReport;
    }

    public QSLRecord(HashMap<String, String> map) {
        isLotW_import = true;//data imported from outside
        if (map.containsKey("CALL")) {//other station's callsign
            toCallsign = map.get("CALL");
        }
        if (map.containsKey("STATION_CALLSIGN")) {//my callsign
            myCallsign = map.get("STATION_CALLSIGN");
        } else {
            myCallsign = "";
        }
        if (map.containsKey("BAND")) {//band (wavelength)
            bandLength = map.get("BAND");
        } else {
            bandLength = "";
        }

        if (map.containsKey("FREQ")) {//carrier frequency
            try {//convert float to Long
                float freq = Float.parseFloat(Objects.requireNonNull(map.get("FREQ")));
                bandFreq = Math.round(freq * 1000000);
            } catch (NumberFormatException e) {
                isInvalid=true;
                errorMSG="freq:"+e.getMessage();
                e.printStackTrace();
                Log.e(TAG, "QSLRecord: freq" + e.getMessage());
            }
        }
        if (map.containsKey("MODE")) {//mode
            mode = map.get("MODE");
        } else {
            mode = "";
        }
        if (map.containsKey("QSO_DATE")) {//QSO date
            qso_date = map.get("QSO_DATE");
        } else {
            qso_date = "";
        }
        if (map.containsKey("TIME_ON")) {//QSO start time
            time_on = map.get("TIME_ON");
        } else {
            time_on = "";
        }
        if (map.containsKey("QSO_DATE_OFF")) {//QSO end date; only JTDX has this field.
            qso_date_off = map.get("QSO_DATE_OFF");
        } else {
            qso_date_off = qso_date;
        }
        if (map.containsKey("TIME_OFF")) {//QSO end time; n1mm, Log32 and JTDX have it, LoTW does not
            time_off = map.get("TIME_OFF");
        } else {
            time_off = "";
        }
        if (map.containsKey("QSL_RCVD")) {//QSL confirmation, present in LoTW.
            isLotW_QSL = Objects.requireNonNull(map.get("QSL_RCVD")).equalsIgnoreCase("Y");
        }
        if (map.containsKey("LOTW_QSL_RCVD")) {//QSL confirmation, present in log32.
            isLotW_QSL = Objects.requireNonNull(map.get("LOTW_QSL_RCVD")).equalsIgnoreCase("Y");
        }
        if (map.containsKey("QSL_MANUAL")) {//QSL confirmation, present in LoTW.
            isQSL = Objects.requireNonNull(map.get("QSL_MANUAL")).equalsIgnoreCase("Y");
        }

        if (map.containsKey("MY_GRIDSQUARE")) {//my grid (lotw and log32 have it; lotw may not, depending on settings) N1MM has no grid
            myMaidenGrid = map.get("MY_GRIDSQUARE");
        } else {
            myMaidenGrid = "";
        }

        if (map.containsKey("GRIDSQUARE")) {//other station's grid (lotw and log32 have it; lotw may not, depending on settings) N1MM has no grid
            toMaidenGrid = map.get("GRIDSQUARE");
        } else {
            toMaidenGrid = "";
        }


        if (map.containsKey("RST_RCVD")) {//received report; n1mm, log32 and jtdx have it, LoTW does not
            try {//convert float to Long
                receivedReport = Integer.parseInt(Objects.requireNonNull(map.get("RST_RCVD").trim()));
            } catch (NumberFormatException e) {
                isInvalid=true;
                errorMSG="RST_RCVD:"+e.getMessage();
                e.printStackTrace();
                Log.e(TAG, "QSLRecord: RST_RCVD:" + e.getMessage());
            }
        } else {
            receivedReport = -120;
        }

        if (map.containsKey("RST_SENT")) {//sent report; n1mm, log32 and jtdx have it, LoTW does not
            try {//convert float to Long
                sendReport = Integer.parseInt(Objects.requireNonNull(map.get("RST_SENT").trim()));
            } catch (NumberFormatException e) {
                isInvalid=true;
                errorMSG="RST_SENT:"+e.getMessage();
                e.printStackTrace();
                Log.e(TAG, "QSLRecord: RST_SENT:" + e.getMessage());
            }
        } else {
            sendReport = -120;
        }
        if (map.containsKey("COMMENT")) {//comment, present in JTDX
            comment = map.get("COMMENT");
        } else {
            comment = String.format(GeneralVariables.getStringFromResource(R.string.qsl_record_import_time)
                    , UtcTimer.getDatetimeStr(UtcTimer.getSystemTime()));
        }


    }

    /**
     * SWL QSO hint
     *
     * @return hint
     */
    public String swlQSOInfo() {
        return String.format("QSO of SWL:%s<--%s", toCallsign, myCallsign);
    }

    @Override
    public String toString() {
        return "QSLRecord{" +
                "id=" + id +
                ", qso_date='" + qso_date + '\'' +
                ", time_on='" + time_on + '\'' +
                ", qso_date_off='" + qso_date_off + '\'' +
                ", time_off='" + time_off + '\'' +
                ", myCallsign='" + myCallsign + '\'' +
                ", myMaidenGrid='" + myMaidenGrid + '\'' +
                ", toCallsign='" + toCallsign + '\'' +
                ", toMaidenGrid='" + toMaidenGrid + '\'' +
                ", sendReport=" + sendReport +
                ", receivedReport=" + receivedReport +
                ", mode='" + mode + '\'' +
                ", bandLength='" + bandLength + '\'' +
                ", bandFreq=" + bandFreq +
                ", wavFrequency=" + wavFrequency +
                ", isQSL=" + isQSL +
                ", isLotW_import=" + isLotW_import +
                ", isLotW_QSL=" + isLotW_QSL +
                ", saved=" + saved +
                ", comment='" + comment + '\'' +
                '}';
    }

    public String toHtmlString() {
        String ss = saved ? "<font color=red>, saved=true</font>" : ", saved=false";
        return "QSLRecord{" +
                "id=" + id +
                ", qso_date='" + qso_date + '\'' +
                ", time_on='" + time_on + '\'' +
                ", qso_date_off='" + qso_date_off + '\'' +
                ", time_off='" + time_off + '\'' +
                ", myCallsign='" + myCallsign + '\'' +
                ", myMaidenGrid='" + myMaidenGrid + '\'' +
                ", toCallsign='" + toCallsign + '\'' +
                ", toMaidenGrid='" + toMaidenGrid + '\'' +
                ", sendReport=" + sendReport +
                ", receivedReport=" + receivedReport +
                ", mode='" + mode + '\'' +
                ", bandLength='" + bandLength + '\'' +
                ", bandFreq=" + bandFreq +
                ", wavFrequency=" + wavFrequency +
                ", isQSL=" + isQSL +
                ", isLotW_import=" + isLotW_import +
                ", isLotW_QSL=" + isLotW_QSL +
                ss +
                ", comment='" + comment + '\'' +
                '}';
    }

    public String getBandLength() {
        return bandLength;
    }

    public String getToCallsign() {
        return toCallsign;
    }

    public String getToMaidenGrid() {
        return toMaidenGrid;
    }

    public String getMode() {
        return mode;
    }

    public long getBandFreq() {
        return bandFreq;
    }

    public int getWavFrequency() {
        return wavFrequency;
    }


    public String getMyCallsign() {
        return myCallsign;
    }

    public String getMyMaidenGrid() {
        return myMaidenGrid;
    }

    public void setMyMaidenGrid(String myMaidenGrid) {
        this.myMaidenGrid = myMaidenGrid;
    }

    public int getSendReport() {
        return sendReport;
    }

    public int getReceivedReport() {
        return receivedReport;
    }

    public String getQso_date() {
        return qso_date;
    }

    public String getTime_on() {
        return time_on;
    }

    public String getQso_date_off() {
        return qso_date_off;
    }

    public String getTime_off() {
        return time_off;
    }

    public String getStartTime() {
        return qso_date + "-" + time_on;
    }

    public String getEndTime() {
        return qso_date_off + "-" + time_off;
    }

    public String getComment() {
        return comment;
    }


    public void setToMaidenGrid(String toMaidenGrid) {
        this.toMaidenGrid = toMaidenGrid;
    }

    public void setSendReport(int sendReport) {
        this.sendReport = sendReport;
    }

    public void setReceivedReport(int receivedReport) {
        this.receivedReport = receivedReport;
    }

    public void setQso_date(String qso_date) {
        this.qso_date = qso_date;
    }

    public void setTime_on(String time_on) {
        this.time_on = time_on;
    }
}
