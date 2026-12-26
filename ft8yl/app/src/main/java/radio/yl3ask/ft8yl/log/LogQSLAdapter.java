package radio.yl3ask.ft8yl.log;

import static radio.yl3ask.ft8yl.AppContext.preferences;
/**
 * List of QSO logs.
 * @author BGY70Z
 * @date 2023-03-20
 */

import radio.yl3ask.ft8yl.database.DatabaseWork;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.ContextMenu;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;

import java.util.ArrayList;

public class LogQSLAdapter extends RecyclerView.Adapter<LogQSLAdapter.LogQSLItemHolder> {
    private ArrayList<QSLRecordStr> qslRecords=new ArrayList<>();
    private final MainViewModel mainViewModel;
    private final Context context;

    public LogQSLAdapter(Context context, MainViewModel mainViewModel) {
        this.mainViewModel = mainViewModel;
        this.context = context;
    }

    @NonNull
    @Override
    public LogQSLItemHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater layoutInflater = LayoutInflater.from(parent.getContext());
        View view = layoutInflater.inflate(R.layout.log_row, parent, false);
        return new LogQSLItemHolder(view);
    }


    @SuppressLint("NotifyDataSetChanged")
    public void setQSLList(ArrayList<QSLRecordStr> list) {
        qslRecords.addAll(list);
        notifyDataSetChanged();
    }

    /**
     * Clear the record list
     */
    public void clearRecords(){
        qslRecords.clear();
    }

    /** Where a contact is now: the list may have been read again, into new objects, since it was picked. */
    private int positionOf(QSLRecordStr record) {
        for (int i = 0; i < qslRecords.size(); i++) if (qslRecords.get(i).id == record.id) return i;
        return RecyclerView.NO_POSITION;
    }

    public void delete(QSLRecordStr record) {
        mainViewModel.databaseOpr.deleteQSLByID(record.id);
        int position = positionOf(record);
        if (position == RecyclerView.NO_POSITION) return;
        qslRecords.remove(position);
        notifyItemRemoved(position);
    }

    public QSLRecordStr getRecord(int position) {
        return qslRecords.get(position);
    }

    /** Changes the manual confirmation flag. */
    public void setConfirmed(QSLRecordStr record, boolean confirmed) {
        mainViewModel.databaseOpr.setQSLTableIsQSL(confirmed, record.id);
        int position = positionOf(record);
        if (position == RecyclerView.NO_POSITION) return;
        qslRecords.get(position).isQSL = confirmed;
        notifyItemChanged(position);
    }

    @Override
    public void onBindViewHolder(@NonNull LogQSLItemHolder holder, int position) {
        if (holder.lookup != null) holder.lookup.cancel();
        holder.record = qslRecords.get(position);
        QSLRecordStr record = holder.record;

        holder.call.setText(record.getCall());
        holder.bandMode.setText(LogText.join(LogText.band(record.getBand()), record.getMode()));

        int status;
        if (record.isLotW_QSL) status = R.string.qsl_lotw_confirmation;
        else if (record.isQSL) status = R.string.qsl_manual_confirmation;
        else status = R.string.qsl_unconfirmed;
        holder.status.setText(status);
        holder.status.setTextColor(ContextCompat.getColor(context, status == R.string.qsl_unconfirmed
                ? R.color.is_not_qsl_text_color : R.color.is_qsl_text_color));

        String sent = LogText.report(record.getRst_sent());
        String rcvd = LogText.report(record.getRst_rcvd());
        String reports = sent.isEmpty() && rcvd.isEmpty()
                ? "" : context.getString(R.string.log_reports, sent, rcvd);
        String station = record.getStation_callsign();
        String as = station == null || station.isEmpty() || station.equalsIgnoreCase(preferences().myCallsign)
                ? "" : context.getString(R.string.log_station, station);
        holder.detail.setText(LogText.join(
                LogText.span(record.getTime_on(), record.getTime_off(), LogText.thisYear()), reports, as));

        String comment = LogText.comment(record.getComment());
        holder.comment.setText(comment);
        holder.comment.setVisibility(comment == null || comment.isEmpty() ? View.GONE : View.VISIBLE);

        showWhere(holder);
        if (record.where == null || record.where.isEmpty()) {
            holder.lookup = GeneralVariables.callsignDatabase.getCallsignInformation(
                    record.getCall(), info -> {
                        if (holder.getAdapterPosition() == RecyclerView.NO_POSITION) return;
                        record.where = info.CountryNameEn;
                        showWhere(holder);
                    });
        }
    }

    private static void showWhere(LogQSLItemHolder holder) {
        QSLRecordStr record = holder.record;
        holder.where.setText(LogText.join(record.where, record.getGridsquare(),
                MaidenheadGrid.getDistStr(record.getMy_gridsquare(), record.getGridsquare())));
    }

    @Override
    public void onViewRecycled(@NonNull LogQSLItemHolder holder) {
        if (holder.lookup != null) holder.lookup.cancel();
        holder.lookup = null;
    }

    @Override
    public int getItemCount() {
        return qslRecords.size();
    }

    static class LogQSLItemHolder extends RecyclerView.ViewHolder {
        DatabaseWork.Request lookup;
        QSLRecordStr record;
        final TextView call, bandMode, where, status, detail, comment;

        public LogQSLItemHolder(@NonNull View itemView) {
            super(itemView);
            call = itemView.findViewById(R.id.logCall);
            bandMode = itemView.findViewById(R.id.logBandMode);
            where = itemView.findViewById(R.id.logWhere);
            status = itemView.findViewById(R.id.logStatus);
            detail = itemView.findViewById(R.id.logDetail);
            comment = itemView.findViewById(R.id.logComment);

            itemView.setOnCreateContextMenuListener(new View.OnCreateContextMenuListener() {
                @Override
                public void onCreateContextMenu(ContextMenu contextMenu, View view
                        , ContextMenu.ContextMenuInfo contextMenuInfo) {
                    view.setTag(record);
                    //menu item params i1: group, i2: id, i3: display order
                    if (record.isQSL) {
                        contextMenu.add(0, 0, 0
                                , String.format(GeneralVariables.getStringFromResource(R.string.qsl_cancel_confirmation)
                                        , record.getCall())).setActionView(view);
                    } else {
                        contextMenu.add(0, 1, 0
                                , String.format(GeneralVariables.getStringFromResource(R.string.qsl_manual_confirmation_s)
                                        , record.getCall())).setActionView(view);
                    }
                    contextMenu.add(0, 2, 0
                            , String.format(GeneralVariables.getStringFromResource(R.string.qsl_qrz_confirmation_s)
                                    , record.getCall())).setActionView(view);

                    if (record.getGridsquare() != null && !record.getGridsquare().equals("")
                            && record.getMy_gridsquare() != null && !record.getMy_gridsquare().equals("")) {
                        contextMenu.add(0, 3, 0
                                        , GeneralVariables.getStringFromResource(R.string.log_menu_location))
                                .setActionView(view);
                    }
                }
            });
        }
    }
}
