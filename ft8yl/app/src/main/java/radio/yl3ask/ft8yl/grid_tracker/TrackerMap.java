package radio.yl3ask.ft8yl.grid_tracker;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.database.DatabaseOpr;
import radio.yl3ask.ft8yl.log.QSLRecordStr;

/** What the grid tracker shows on a map: worked grids, decodes, QSO records and their popups. */
public interface TrackerMap {
    /** A grid's state only ever rises: heard (QSX), worked (QSO), confirmed (QSL). */
    enum GridMode { QSX, QSO, QSL }

    /** Which popups open by themselves: all, only for new zones and unworked stations, or none. */
    enum ShowTipsMode { ALL, NEW, NONE }

    void initMap(String grid);

    /** A decoded message: its grid, the path between the stations and, for a CQ, a marker. */
    void addMessage(Ft8Message msg, DatabaseOpr db);

    /** A logged QSO: the worked grid and the path from our grid. */
    void addRecord(QSLRecordStr record);

    /** Raises a grid's state; returns false if the grid was not on the map yet. */
    boolean markGrid(String grid, GridMode mode);

    /** Brings a CQ station into view with its popup open. */
    void focusCq(Ft8Message msg, DatabaseOpr db);

    /** Highlights a message's path, fits it in view and opens its popup; false without a path. */
    boolean focusPath(Ft8Message msg, DatabaseOpr db);

    /** Removes the previous slot's paths and CQ markers when a new decode starts. */
    void clearDecodes();

    void hidePopups();

    /** Opens popups as the tips mode and the CQ / heard switches say. */
    void showPopups();

    void setShowCQ(boolean show);

    void setShowQSX(boolean show);

    void setShowTipsMode(ShowTipsMode mode);

    void refresh();
}
