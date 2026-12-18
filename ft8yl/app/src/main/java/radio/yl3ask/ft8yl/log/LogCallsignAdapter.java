package radio.yl3ask.ft8yl.log;

import static radio.yl3ask.ft8yl.AppContext.preferences;
/**
 * List of worked callsigns in the log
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

public class LogCallsignAdapter extends RecyclerView.Adapter<LogCallsignAdapter.LogCallsignItemHolder> {
    //private ArrayList<QSLCallsignRecord> callsignRecords=new ArrayList<>();
    private final MainViewModel mainViewModel;
    private final Context context;

    public LogCallsignAdapter(Context context,MainViewModel mainViewModel) {
        this.mainViewModel = mainViewModel;
        this.context=context;
    }

    @NonNull
    @Override
    public LogCallsignItemHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater layoutInflater = LayoutInflater.from(parent.getContext());
        View view = layoutInflater.inflate(R.layout.log_row, parent, false);
        return new LogCallsignItemHolder(view);
    }




    /**
     * Get a record
     * @param position position
     * @return record
     */
    public QSLCallsignRecord getRecord(int position){
        return mainViewModel.callsignRecords.get(position);
    }
    /**
     * Return the query results
     * @param records records
     */
    @SuppressLint("NotifyDataSetChanged")
    public void setQSLCallsignList(ArrayList<QSLCallsignRecord> records){
        mainViewModel.callsignRecords.addAll(records);
        //mainViewModel.callsignRecords=records;
        notifyDataSetChanged();
    }

    /**
     * Clear records
     */
    public void clearRecords(){
        mainViewModel.callsignRecords.clear();
    }

    @Override
    public void onBindViewHolder(@NonNull LogCallsignItemHolder holder, int position) {
        if (holder.lookup != null) holder.lookup.cancel();
        holder.record = mainViewModel.callsignRecords.get(position);
        QSLCallsignRecord record = holder.record;

        holder.call.setText(record.getCallsign());
        holder.bandMode.setText(LogText.join(LogText.band(record.getBand()), record.getMode()));

        int status;
        if (record.isLotW_QSL) status = R.string.lotw_confirmation;
        else if (record.isQSL) status = R.string.manual_confirmation;
        else status = R.string.unconfirmed;
        holder.status.setText(status);
        holder.status.setTextColor(ContextCompat.getColor(context, status == R.string.unconfirmed
                ? R.color.is_not_qsl_text_color : R.color.is_qsl_text_color));

        holder.comment.setVisibility(View.GONE);
        show(holder);
        if (record.where == null) {
            holder.lookup = GeneralVariables.callsignDatabase.getCallsignInformation(
                    record.getCallsign(), info -> {
                        if (holder.getAdapterPosition() == RecyclerView.NO_POSITION) return;
                        record.where = info.CountryNameEn;
                        record.dxccStr = context.getString(R.string.log_zones, info.CQZone, info.ITUZone);
                        show(holder);
                    });
        }
    }

    /** The lines that fill in once the callsign's country is looked up. */
    private void show(LogCallsignItemHolder holder) {
        QSLCallsignRecord record = holder.record;
        holder.where.setText(LogText.join(record.where, record.getGrid(),
                MaidenheadGrid.getDistStr(preferences().myMaidenheadGrid, record.getGrid())));
        holder.detail.setText(LogText.join(
                context.getString(R.string.log_last_time, LogText.when(record.getLastTime(), LogText.thisYear())),
                record.dxccStr));
    }

    @Override
    public void onViewRecycled(@NonNull LogCallsignItemHolder holder) {
        if (holder.lookup != null) holder.lookup.cancel();
        holder.lookup = null;
    }

    @Override
    public int getItemCount() {
        return mainViewModel.callsignRecords.size();
    }

    static class LogCallsignItemHolder extends RecyclerView.ViewHolder {
        DatabaseWork.Request lookup;
        QSLCallsignRecord record;
        final TextView call, bandMode, where, status, detail, comment;

        public LogCallsignItemHolder(@NonNull View itemView) {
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
                    view.setTag(getAdapterPosition());
                    contextMenu.add(0,2,0
                            ,String.format(GeneralVariables.getStringFromResource(R.string.qsl_qrz_confirmation_s)
                                    ,record.getCallsign())).setActionView(view);
                }
            });
        }
    }
}
