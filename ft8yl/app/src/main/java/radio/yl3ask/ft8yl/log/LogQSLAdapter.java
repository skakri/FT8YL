package radio.yl3ask.ft8yl.log;

import static radio.yl3ask.ft8yl.AppContext.preferences;
/**
 * List of QSO logs.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.ContextMenu;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.ui.GroupedRows;

import java.util.ArrayList;

public class LogQSLAdapter extends RecyclerView.Adapter<LogQSLAdapter.LogQSLItemHolder> implements GroupedRows {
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
        return new LogQSLItemHolder(parent);
    }

    @Override public boolean startsGroup(int position) {
        return LogText.startsDay(qslRecords.get(position).getTime_on(),
                position == 0 ? null : qslRecords.get(position - 1).getTime_on());
    }

    @Override public String groupLabel(Context context, int position) {
        return LogText.day(qslRecords.get(position).getTime_on(), LogText.thisYear());
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setQSLList(ArrayList<QSLRecordStr> list) {
        int shown = qslRecords.size();
        qslRecords.addAll(list);
        // A further page must not redraw the rows being scrolled.
        if (shown == 0) notifyDataSetChanged();
        else notifyItemRangeInserted(shown, list.size());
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
        if (position < qslRecords.size()) notifyItemChanged(position); // it may open the day now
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
        QSLRecordStr record = holder.record = qslRecords.get(position);
        holder.show(startsGroup(position) ? groupLabel(context, position) : null,
                record.getTime_on(), record.getBand(), record.getMode(), record.isQSL, record.isLotW_QSL);
        holder.call.setText(LogText.join(record.getCall(), record.getGridsquare()));
        holder.sent.setText(LogText.report(record.getRst_sent()));
        holder.rcvd.setText(LogText.report(record.getRst_rcvd()));
        holder.distance.setText(MaidenheadGrid.getDistStr(record.getMy_gridsquare(), record.getGridsquare()));

        String station = record.getStation_callsign();
        String as = station == null || station.isEmpty() || station.equalsIgnoreCase(preferences().myCallsign)
                ? "" : context.getString(R.string.log_station, station);
        LogRow.show(holder.note, LogText.join(as, LogText.comment(record.getComment())));

        holder.where.setText(record.where);
        if (record.where == null || record.where.isEmpty()) {
            holder.lookup = GeneralVariables.callsignDatabase.getCallsignInformation(
                    record.getCall(), info -> {
                        if (holder.getAdapterPosition() == RecyclerView.NO_POSITION) return;
                        record.where = info.CountryNameEn;
                        holder.where.setText(record.where);
                    });
        }
    }

    @Override
    public void onViewRecycled(@NonNull LogQSLItemHolder holder) {
        holder.recycled();
    }

    @Override
    public int getItemCount() {
        return qslRecords.size();
    }

    static class LogQSLItemHolder extends LogRow {
        QSLRecordStr record;

        LogQSLItemHolder(@NonNull ViewGroup parent) {
            super(parent);
            card.setOnCreateContextMenuListener(new View.OnCreateContextMenuListener() {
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
