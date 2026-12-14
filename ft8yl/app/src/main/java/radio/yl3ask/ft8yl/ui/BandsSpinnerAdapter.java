package radio.yl3ask.ft8yl.ui;

import radio.yl3ask.ft8yl.database.OperationBand;

final class BandsSpinnerAdapter extends TextChoiceAdapter {
    @Override public int getCount() { return OperationBand.bandList == null ? 0 : OperationBand.bandList.size(); }
    @Override public Object getItem(int i) { return OperationBand.bandList.get(i); }
    @Override String label(int i) { return OperationBand.getBandInfo(i); }
}
