package radio.yl3ask.ft8yl.ft8transmit;
/**
 * List of QSO records
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.log.QSLRecord;

import java.util.ArrayList;

public class QslRecordList extends ArrayList<QSLRecord> {

    /**
     * Check whether there is a QSO record for the callsign
     * @param callsign callsign
     * @return the record, or null if none
     */
    public QSLRecord getRecordByCallsign(String callsign){
        for (int i = this.size()-1; i >=0 ; i--) {
            if (this.get(i).getToCallsign().equals(callsign)){
                return this.get(i);
            }
        }
        return null;
    }

    /**
     * Check by callsign whether a QSO record exists and has been saved. No record counts as not saved.
     * @param callsign callsign
     * @return whether it has been saved
     */
    public boolean getSavedRecByCallsign(String callsign){
        QSLRecord record=getRecordByCallsign(callsign);
        if (record==null){
            return false;
        }else {
            return record.saved;
        }
    }

    /**
     * Add a QSO record; update it if it already exists
     * @param record QSO record
     * @return QSO record
     */
    public QSLRecord addQSLRecord(QSLRecord record){
        if (record.getToCallsign().equals("CQ")) return null;
        //clear QSO records already saved
        //for (int i = this.size()-1; i >=0 ; i--) {
        //    if (this.get(i).getToCallsign().equals(record.getToCallsign())){
        //        if (this.get(i).saved){
        //            this.remove(i);
        //        }
        //    }
        //}
        //look for a record already in the list but not yet saved
        QSLRecord oldRecord= getRecordByCallsign(record.getToCallsign());
        if (oldRecord==null){
            this.add(record);
            return record;
        }else {
            oldRecord.update(record);
        }
        return oldRecord;
    }

    /**
     * Remove callsigns already saved
     * @param record
     */
    public void deleteIfSaved(QSLRecord record){
        //clear QSO records already saved
        for (int i = this.size()-1; i >=0 ; i--) {
            if (this.get(i).getToCallsign().equals(record.getToCallsign())){
                if (this.get(i).saved){
                    this.remove(i);
                }
            }
        }
    }

    public String toHTML(){
        StringBuilder html=new StringBuilder();
        for (int i = 0; i < this.size(); i++) {
            if (i%2==0) {
                html.append("<tr>");
                html.append(String.format("<td class=\"default\" >%s</td>", this.get(i).toHtmlString()));
                html.append("<br>\n</tr>\n");
            }else {
                html.append("<tr  class=\"bbb\">>");
                html.append(String.format("<td class=\"default\" >%s</td>", this.get(i).toHtmlString()));
                html.append("<br>\n</tr>\n");
            }

        }
        return html.toString();
    }

}
