package radio.yl3ask.ft8yl.ui;

import java.util.List;
import radio.yl3ask.ft8yl.database.OperationBand;

/** One set of band rows; a new set of rows gets a new adapter. */
final class BandsSpinnerAdapter extends TextChoiceAdapter {
    final List<OperationBand.Band> rows;

    BandsSpinnerAdapter(List<OperationBand.Band> rows) { this.rows = rows; }

    @Override public int getCount() { return rows.size(); }
    @Override public Object getItem(int i) { return rows.get(i); }
    @Override String label(int i) { return rows.get(i).getBandInfo(); }
}
