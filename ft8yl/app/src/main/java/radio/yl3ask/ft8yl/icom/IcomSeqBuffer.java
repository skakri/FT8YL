package radio.yl3ask.ft8yl.icom;
/**
 * Buffer of Icom command data.
 * @author BGY70Z
 * @date 2023-03-20
 */

import java.util.ArrayList;

public class IcomSeqBuffer {
    private long last=System.currentTimeMillis();

    public static class SeqBufEntry {
        public short seq;//Sequence number
        public byte[] data;//Data
        public long addedAt;//Time added, kept at most 10 seconds

        public SeqBufEntry(short seq, byte[] data) {
            this.seq = seq;
            this.data = data;
            addedAt = System.currentTimeMillis();
        }
    }

    public ArrayList<SeqBufEntry> entries = new ArrayList<>();

    /**
     * Add a command to the buffer by sequence number
     *
     * @param seq  sequence number
     * @param data command
     */
    public synchronized void add(short seq, byte[] data) {
        entries.add(new SeqBufEntry(seq, data));
        last=System.currentTimeMillis();
        purgeOldEntries();//Remove excess history
    }

    /**
     * Drop old commands to keep the buffer within its limit
     */
    public void purgeOldEntries() {
        if (entries.size() == 0) return;
        long now=System.currentTimeMillis();
        for (int i = entries.size()-1; i >=0 ; i--) {//Remove history older than 10 seconds
            if (now-entries.get(i).addedAt>IComPacketTypes.PURGE_MILLISECONDS){
                entries.remove(i);
            }
        }

        //while (entries.size() > MaxBufferCount) {
        //    entries.remove(0);
        //}
    }

    /**
     * Look up a past command in the buffer by sequence number
     *
     * @param seqNum sequence number
     * @return command data, or NULL if not found.
     */
    public synchronized byte[] get(int seqNum) {
        int founded = -1;
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).seq == seqNum) {
                founded = i;
            }
        }
        if (founded != -1) {
            return entries.get(founded).data;
        } else {
            return null;
        }
    }
    public long getTimeOut(){
        return System.currentTimeMillis()-last;
    }
}
