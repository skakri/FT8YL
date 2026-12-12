package radio.yl3ask.ft8yl.grid_tracker;

import java.util.Arrays;
import java.util.List;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.log.QSLRecordStr;

/** Sends everything to every map, so switching maps keeps what was drawn. */
final class TrackerMaps implements TrackerMap {
    private final List<TrackerMap> maps;

    TrackerMaps(TrackerMap... maps) {
        this.maps = Arrays.asList(maps);
    }

    @Override public void initMap(String grid) { for (TrackerMap m : maps) m.initMap(grid); }
    @Override public void addMessage(Ft8Message msg, DatabaseOpr db) { for (TrackerMap m : maps) m.addMessage(msg, db); }
    @Override public void addRecord(QSLRecordStr record) { for (TrackerMap m : maps) m.addRecord(record); }

    @Override public boolean markGrid(String grid, GridMode mode) {
        boolean known = true;
        for (TrackerMap m : maps) known &= m.markGrid(grid, mode);
        return known;
    }

    @Override public void focusCq(Ft8Message msg, DatabaseOpr db) { for (TrackerMap m : maps) m.focusCq(msg, db); }

    @Override public boolean focusPath(Ft8Message msg, DatabaseOpr db) {
        boolean shown = false;
        for (TrackerMap m : maps) shown |= m.focusPath(msg, db);
        return shown;
    }

    @Override public void clearDecodes() { for (TrackerMap m : maps) m.clearDecodes(); }
    @Override public void hidePopups() { for (TrackerMap m : maps) m.hidePopups(); }
    @Override public void showPopups() { for (TrackerMap m : maps) m.showPopups(); }
    @Override public void setShowCQ(boolean show) { for (TrackerMap m : maps) m.setShowCQ(show); }
    @Override public void setShowQSX(boolean show) { for (TrackerMap m : maps) m.setShowQSX(show); }
    @Override public void setShowTipsMode(ShowTipsMode mode) { for (TrackerMap m : maps) m.setShowTipsMode(mode); }
    @Override public void refresh() { for (TrackerMap m : maps) m.refresh(); }
}
