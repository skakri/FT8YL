package radio.yl3ask.ft8yl.html;
/**
 * HTTP server pages. Database access does not need to be async.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import static radio.yl3ask.ft8yl.html.HtmlContext.HTML_STRING;

import android.annotation.SuppressLint;
import android.database.Cursor;
import android.util.Log;

import radio.yl3ask.ft8yl.Ft8Message;
import radio.yl3ask.ft8yl.GeneralVariables;
import radio.yl3ask.ft8yl.MainViewModel;
import radio.yl3ask.ft8yl.R;
import radio.yl3ask.ft8yl.connector.CableSerialPort;
import radio.yl3ask.ft8yl.connector.ConnectMode;
import radio.yl3ask.ft8yl.database.AfterInsertQSLData;
import radio.yl3ask.ft8yl.database.ControlMode;
import radio.yl3ask.ft8yl.database.RigNameList;
import radio.yl3ask.ft8yl.log.LogFileImport;
import radio.yl3ask.ft8yl.log.QSLRecord;
import radio.yl3ask.ft8yl.maidenhead.MaidenheadGrid;
import radio.yl3ask.ft8yl.rigs.BaseRigOperation;
import radio.yl3ask.ft8yl.timer.UtcTimer;


import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import java.util.Locale;

import radio.yl3ask.ft8yl.LogExt;
import org.nanohttpd.protocols.http.IHTTPSession;
import org.nanohttpd.protocols.http.NanoHTTPD;
import org.nanohttpd.protocols.http.request.Method;
import org.nanohttpd.protocols.http.response.Response;
import org.nanohttpd.protocols.http.response.Status;
import org.nanohttpd.protocols.http.HTTPSession;

import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

import java.util.List;

import java.util.Arrays;
import java.io.BufferedWriter;

@SuppressWarnings("ConstantConditions")
public class LogHttpServer extends NanoHTTPD {
    private final MainViewModel mainViewModel;
    public static int DEFAULT_PORT = 7050;
    private static final String TAG = "LOG HTTP";

    private ImportTaskList importTaskList = new ImportTaskList();//log import task list

    public LogHttpServer(MainViewModel viewModel, int port) {
        super(port);
        this.mainViewModel = viewModel;

    }

    private static final java.util.Set<String> CHANGES_DATA = new java.util.HashSet<>(Arrays.asList(
            "ADDFOLLOW", "DELFOLLOW", "DELQSL", "DELQSLCALLSIGN", "IMPORTLOGDATA", "CANCELTASK"));

    /**
     * Any web page the phone opens can make it fetch http://127.0.0.1:7050/DELQSL/...; only accept
     * changes linked or posted from this server's own pages. A missing Referer is refused too.
     */
    private static boolean fromOwnPage(IHTTPSession session) {
        String referer = session.getHeaders().get("referer");
        String host = session.getHeaders().get("host");
        if (referer == null || host == null) return false;
        // A rebound attacker name would match its own Referer; the phone is only reached by address.
        if (!host.matches("(localhost|[0-9.]+|\\[[0-9a-fA-F:.]+\\])(:[0-9]+)?")) return false;
        try {
            return host.equalsIgnoreCase(new java.net.URI(referer).getRawAuthority());
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    /** True when given is the app's web PIN. No PIN is loaded yet: nothing matches. */
    public static boolean pinMatches(String given) {
        String pin = GeneralVariables.webPin;
        return given != null && !pin.isEmpty() && java.security.MessageDigest.isEqual(
                given.getBytes(StandardCharsets.UTF_8), pin.getBytes(StandardCharsets.UTF_8));
    }

    /** HTTP Basic auth with any user name and the web PIN as the password. */
    public static boolean pinAccepted(IHTTPSession session) {
        String auth = session.getHeaders().get("authorization");
        if (auth == null || !auth.regionMatches(true, 0, "Basic ", 0, 6)) return false;
        try {
            String userPass = new String(java.util.Base64.getDecoder().decode(auth.substring(6).trim()), StandardCharsets.UTF_8);
            int colon = userPass.indexOf(':');
            return colon >= 0 && pinMatches(userPass.substring(colon + 1));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static Response pinRequired() {
        Response response = Response.newFixedLengthResponse(Status.UNAUTHORIZED, MIME_PLAINTEXT,
                "Enter the web PIN shown in the app's log export screen as the password.");
        response.addHeader("WWW-Authenticate", "Basic realm=\"FT8YL log\", charset=\"UTF-8\"");
        return response;
    }

    /**
     * " AND (SUBSTR(column,1,8)>='YYYYMMDD')" bounds for a page's date range. Only 8-digit dates
     * get in, so the clause cannot carry quotes or a '%' into the later String.format of the query.
     */
    private static String dateFilter(String column, String start, String end) {
        StringBuilder sql = new StringBuilder();
        String from = start == null ? "" : start.replace("-", "");
        String to = end == null ? "" : end.replace("-", "");
        if (from.matches("\\d{8}")) sql.append(" AND (SUBSTR(").append(column).append(",1,8)>='").append(from).append("') ");
        if (to.matches("\\d{8}")) sql.append(" AND (SUBSTR(").append(column).append(",1,8)<='").append(to).append("') ");
        return sql.toString();
    }

    /** Database text is HTML-escaped as it is read: imported ADIF fields reach these pages. */
    private static Cursor html(Cursor cursor) {
        return new android.database.CursorWrapper(cursor) {
            @Override
            public String getString(int columnIndex) {
                String value = super.getString(columnIndex);
                return value == null ? null : escapeHtml(value);
            }
        };
    }

    /** A page number or size from the query; anything but a positive integer keeps the fallback. */
    private static int positiveInt(String value, int fallback) {
        try {
            int parsed = Integer.parseInt(value);
            return parsed > 0 ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** The paging, callsign and date values every log page reads; serve() has already HTML-escaped them. */
    private static final class LogQuery {
        final Map<String, String> pars;
        int page;
        final int pageSize;
        final String callsign, startDate, endDate, exportFile;
        /** LIKE pattern for the callsign columns. */
        final String like;
        /** Set by pageRows(). */
        int pageCount;

        LogQuery(IHTTPSession session) {
            pars = session.getParms();
            page = positiveInt(pars.get("page"), 1);
            pageSize = positiveInt(pars.get("pageSize"), 100);
            callsign = pars.getOrDefault("callsign", "");
            startDate = pars.getOrDefault("start_date", "");
            endDate = pars.getOrDefault("end_date", "");
            exportFile = pars.getOrDefault("exportFile", "");
            like = "%" + callsign + "%";
        }
    }

    /** Download name: prefix, then callsign (file-name-unsafe characters as '_') and dates if set. */
    private static String exportFileName(String prefix, LogQuery q) {
        StringBuilder name = new StringBuilder(prefix);
        if (!q.callsign.isEmpty()) name.append('_').append(q.callsign.replaceAll("[/\\\\:?*|\"'<.>]", "_"));
        if (!q.startDate.isEmpty()) name.append('_').append(q.startDate);
        if (!q.endDate.isEmpty()) name.append('_').append(q.endDate);
        return name.append('.').append(q.exportFile).toString();
    }

    /**
     * Counts the rows matching the callsign and extra WHERE terms, clamps q.page to the last page
     * (setting q.pageCount) and returns that page's rows, HTML-escaped.
     */
    private Cursor pageRows(LogQuery q, String table, String callsignWhere, String where, String order) {
        android.database.sqlite.SQLiteDatabase db = mainViewModel.databaseOpr.getDb();
        String filter = " from " + table + " where " + callsignWhere + " " + where;
        String[] args = {q.like, q.like};
        try (Cursor count = db.rawQuery("select count(*)" + filter, args)) {
            count.moveToFirst();
            q.pageCount = Math.round(((float) count.getInt(0) / q.pageSize) + 0.5f);
        }
        if (q.page > q.pageCount) q.page = q.pageCount;
        return html(db.rawQuery("select *" + filter + " order by " + order
                + " LIMIT(" + (q.page - 1) * q.pageSize + ")," + q.pageSize, args));
    }

    /** Page-size, callsign and date-range inputs of the SWL pages; leaves the form open for the pager. */
    private static void searchForm(StringBuilder out, LogQuery q) {
        out.append(String.format("<form >%s , %s" +
                "<input type=number name=pageSize style=\"width:80px\" value=%d>" +//page count and page size
                "<br>\n%s&nbsp;<input type=text name=callsign value=\"%s\">" +//callsign
                "&nbsp;&nbsp;<input type=submit value=\"%s\"><br>\n" +
                "<br>\n%s&nbsp;<input type=date name=\"start_date\" value=\"%s\" onchange=\"javascript:form.submit();\">" +//start date
                "&nbsp;\n%s&nbsp;<input type=date name=end_date value=\"%s\" onchange=\"javascript:form.submit();\"><br>" //end date
                , String.format(GeneralVariables.getStringFromResource(R.string.html_message_page_count), q.pageCount)
                , GeneralVariables.getStringFromResource(R.string.html_message_page_size)
                , q.pageSize
                , GeneralVariables.getStringFromResource(R.string.html_callsign)
                , q.callsign
                , GeneralVariables.getStringFromResource(R.string.html_message_query)
                , GeneralVariables.getStringFromResource(R.string.html_start_date_swl_message)
                , q.startDate
                , GeneralVariables.getStringFromResource(R.string.html_end_date_swl_message)
                , q.endDate));
    }

    /** First, previous, page-number, next and last links; extra adds a page's own filter parameters. */
    private static void pager(StringBuilder out, String uri, LogQuery q, String extra) {
        String href = "<a href=\"" + uri + "?page=";
        String query = "&pageSize=" + q.pageSize + "&callsign=" + q.callsign
                + "&start_date=" + q.startDate + "&end_date=" + q.endDate + extra + "\">";
        out.append(href).append(1).append(query).append("|&lt;</a>")
                .append("&nbsp;&nbsp;").append(href).append(Math.max(1, q.page - 1)).append(query).append("&lt;&lt;</a>")
                .append("<input type=\"number\" name=\"page\" value=").append(q.page).append(" style=\"width:50px\">")
                .append(href).append(Math.min(q.pageCount, q.page + 1)).append(query).append("&gt;&gt;</a>")
                .append("&nbsp;&nbsp;").append(href).append(q.pageCount).append(query).append("&gt;|</a>");
    }

    /** Link that reopens a log page filtered to one callsign; call comes through html(Cursor). */
    private static String callsignLink(String uri, int pageSize, String call) {
        return String.format("<a href=\"%s?&pageSize=%d&callsign=%s\">%s</a>", uri, pageSize,
                call.replace("<", "").replace(">", ""), call.replace("<", "&lt;").replace(">", "&gt;"));
    }

    private static Response attachment(String fileName, String body) {
        Response response = Response.newFixedLengthResponse(Status.OK, "text/plain", body);
        response.addHeader("Content-Disposition", "attachment;filename=" + fileName);
        return response;
    }

    static String escapeHtml(String text) {
        if (text == null) return null;
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&#39;"); break;
                case '&': out.append("&amp;"); break;
                case '\r': case '\n': break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    @Override
    public Response serve(IHTTPSession session) {
		
		// Handle CORS pre-flight first
		if (session.getMethod() == Method.OPTIONS) {
			Response preflight = Response.newFixedLengthResponse(Status.OK, NanoHTTPD.MIME_PLAINTEXT, "");
			preflight.addHeader("Access-Control-Allow-Origin",  "*");
			preflight.addHeader("Access-Control-Allow-Methods", "GET, OPTIONS");
			preflight.addHeader("Access-Control-Allow-Headers", "Content-Type");
			return preflight;
		}
        if (!pinAccepted(session)) return pinRequired();

        // Pages echo query values and path segments into HTML; escape them all once, here.
        for (List<String> values : session.getParameters().values()) values.replaceAll(LogHttpServer::escapeHtml);
        String[] uriList = escapeHtml(session.getUri()).split("/");
        String uri = "";
        String msg;
        Log.i(TAG, "serve uri: " + session.getUri());

        if (uriList.length >= 2) {
            uri = uriList[1];
        }
        if (CHANGES_DATA.contains(uri.toUpperCase(java.util.Locale.ROOT)) && !fromOwnPage(session)) {
            return Response.newFixedLengthResponse(Status.FORBIDDEN, NanoHTTPD.MIME_PLAINTEXT,
                    "Open this from the log server's own pages.");
        }

		// SSE push route
       //}

        if (uri.equalsIgnoreCase("CONFIG")) {//config
            msg = HTML_STRING(getConfig());
        } else if (uri.equalsIgnoreCase("showQSLCallsigns")) {//worked callsigns, with last QSO time
            msg = HTML_STRING(showQslCallsigns(session));
        } else if (uri.equalsIgnoreCase("DEBUG")) {//debug info
            msg = HTML_STRING(showDebug());
        } else if (uri.equalsIgnoreCase("DEBUG_MONITOR")) {//debug monitor
            msg = HTML_STRING(monitor(session));
        } else if (uri.equalsIgnoreCase("SHOWHASH")) {//callsign hash table
            msg = HTML_STRING(showCallsignHash());
        } else if (uri.equalsIgnoreCase("NEWMESSAGE")) {//messages in the current cycle
            msg = HTML_STRING(getNewMessages());
        } else if (uri.equalsIgnoreCase("MESSAGE")) {//saved SWL messages
            return getMessages(session);
        } else if (uri.equalsIgnoreCase("QSOSWLMSG")) {//SWL QSO messages
            return getSWLQsoMessages(session);
        } else if (uri.equalsIgnoreCase("QSOLogs")) {//QSO log
            return getQsoLogs(session);
        } else if (uri.equalsIgnoreCase("CALLSIGNGRID")) {//callsign-to-grid map
            msg = HTML_STRING(showCallGridList());
        } else if (uri.equalsIgnoreCase("GETCALLSIGNQTH")) {
            msg = HTML_STRING(getCallsignQTH(session));
        } else if (uri.equalsIgnoreCase("ALLTABLE")) {//all tables
            msg = HTML_STRING(getAllTableName());
        } else if (uri.equalsIgnoreCase("FOLLOWCALLSIGNS")) {//followed callsigns
            msg = HTML_STRING(getFollowCallsigns());
		} else if (uri.equalsIgnoreCase("ADDFOLLOW")) {// manually add a followed callsign // [MODIFIED] BV6LC
            addFollowCallSign(session);	      // [MODIFIED] BV6LC
			msg = HTML_STRING(getFollowCallsigns());
        } else if (uri.equalsIgnoreCase("DELFOLLOW")) {//delete a followed callsign
            if (uriList.length >= 3) {
                deleteFollowCallSign(uriList[2].replace("_", "/"));
            }
            msg = HTML_STRING(getFollowCallsigns());
        } else if (uri.equalsIgnoreCase("DELQSL")) {
            if (uriList.length >= 3) {
                deleteQSLByMonth(uriList[2].replace("_", "/"));
            }
            msg = HTML_STRING(showQSLTable());
        } else if (uri.equalsIgnoreCase("QSLCALLSIGNS")) {//worked callsigns
            msg = HTML_STRING(getQSLCallsigns());
        } else if (uri.equalsIgnoreCase("QSLTABLE")) {
            msg = HTML_STRING(showQSLTable());
        } else if (uri.equalsIgnoreCase("IMPORTLOG")) {
            msg = HTML_STRING(showImportLog());
        } else if (uri.equalsIgnoreCase("GETIMPORTTASK")) {//polled by the user for live import status
            msg = HTML_STRING(makeGetImportTaskHTML(session));
        } else if (uri.equalsIgnoreCase("CANCELTASK")) {//user cancels the import
            msg = HTML_STRING(doCancelImport(session));
        } else if (uri.equalsIgnoreCase("IMPORTLOGDATA")) {
            msg = HTML_STRING(doImportLogFile(session));
        } else if (uri.equalsIgnoreCase("SHOWALLQSL")) {
            msg = HTML_STRING(showAllQSL());
        } else if (uri.equalsIgnoreCase("SHOWQSL")) {
            msg = uriList.length >= 3 ? HTML_STRING(showQSLByMonth(uriList[2])) : HtmlContext.DEFAULT_HTML();
        } else if (uri.equalsIgnoreCase("DELQSLCALLSIGN")) {//delete a worked callsign
            if (uriList.length >= 3) {
                deleteQSLCallSign(uriList[2].replace("_", "/"));
            }
            msg = HTML_STRING(getQSLCallsigns());
        } else {
            msg = HtmlContext.DEFAULT_HTML();
        }
		
        try {
            Response response;
            if (uri.equalsIgnoreCase("DOWNALLQSL")) {//download the log
                msg = downAllQSl();
				response = Response.newFixedLengthResponse(Status.OK, "text/plain", msg);
				
				
                response.addHeader("Content-Disposition", "attachment;filename=All_log.adi");
            } else if (uri.equalsIgnoreCase("DOWNQSL")) {
                if (uriList.length >= 3) {
                    msg = downQSLByMonth(uriList[2], true);
                } else {
                    msg = HtmlContext.DEFAULT_HTML();
                }
				response = Response.newFixedLengthResponse(Status.OK, "text/plain", msg);
				
                if (uriList.length >= 3)
                    response.addHeader("Content-Disposition", String.format("attachment;filename=log%s.adi", uriList[2]));

            } else if (uri.equalsIgnoreCase("DOWNQSLNOQSL")) {
                if (uriList.length >= 3) {
                    msg = downQSLByMonth(uriList[2], false);
                } else {
                    msg = HtmlContext.DEFAULT_HTML();
                }
				response = Response.newFixedLengthResponse(Status.OK, "text/plain", msg);

                if (uriList.length >= 3)
                    response.addHeader("Content-Disposition", String.format("attachment;filename=log%s.adi", uriList[2]));

            } else if (uri.equalsIgnoreCase("DOWNSOTACSV")) {
                String summit = "";
                Map<String, String> sotaPars = session.getParms();
                if (sotaPars.get("summit") != null) {
                    summit = Objects.requireNonNull(sotaPars.get("summit"));
                }
                String period = (uriList.length >= 3) ? uriList[2] : "ALL";
                response = exportSotaCsvByMonth(summit, period.equalsIgnoreCase("ALL") ? null : period);

            } else {
                response = Response.newFixedLengthResponse(msg);
            }

            return response;//
        } catch (Exception exception) {
            return Response.newFixedLengthResponse(Status.INTERNAL_ERROR, MIME_PLAINTEXT, exception.getMessage());
        }
    }


    @SuppressLint("DefaultLocale")
    private String doImportLogFile(IHTTPSession session) {
        //Is this a POSTed log file?
        if (session.getMethod().equals(Method.POST)
                || session.getMethod().equals(Method.PUT)) {
            Map<String, String> files = new HashMap<>();
            try {
                session.parseBody(files);

                Log.e(TAG, "doImportLogFile: information:" + files.toString());
                String param = files.get("file1");//key of the POST/PUT file
                int sessionId = param.hashCode();

                // Move the NanoHTTPD temp file somewhere stable; otherwise it is deleted after the response, causing ENOENT
                File tempFile = new File(param);
                File stableFile = new File(tempFile.getParent(),
                        "import_" + sessionId + "_" + System.currentTimeMillis() + ".adi");
                String importPath;
                if (tempFile.renameTo(stableFile)) {
                    importPath = stableFile.getAbsolutePath();
                } else {
                    importPath = param; // fall back to the original path if rename fails
                }

                ImportTaskList.ImportTask task = importTaskList.addTask(sessionId);
                LogFileImport logFileImport = new LogFileImport(task, importPath);

                // Import on a separate thread so the web page does not wait too long
                String finalImportPath = importPath;
                new Thread(() -> {
                    try {
                        doImportADI(task, logFileImport);
                    } finally {
                        // Delete the uploaded file however the import ends
                        new File(finalImportPath).delete();
                    }
                }).start();

                //Redirect to the live import status page
                return String.format("<head>\n<meta http-equiv=\"Refresh\" content=\"0; URL=getImportTask?session=%d\" /></head><body></body>"
                        , sessionId);

            } catch (IOException | ResponseException e) {
                e.printStackTrace();
                return String.format(GeneralVariables.getStringFromResource(R.string.html_import_failed)
                        , e.getMessage());
            }
        }
        return GeneralVariables.getStringFromResource(R.string.html_illegal_command);
    }


    private String makeGetImportTaskHTML(IHTTPSession session) {
        Map<String, String> pars = session.getParms();
        if (pars.get("session") != null) {
            String s = Objects.requireNonNull(pars.get("session"));
            int id = Integer.parseInt(s);
            boolean isRunning = importTaskList.checkTaskIsRunning(id);

            String taskHtml = "<div id=\"progressDiv\">" + importTaskList.getTaskHTML(id) + "</div>";

            if (!isRunning) {
                return taskHtml;
            }

            // Poll with fetch() instead of window.location.reload():
            // - replace only the #progressDiv content, no full-page reload
            // - visibilitychange: refresh as soon as the user returns to the tab, without waiting for the timer
            // - a <script id="autoRefresh"> in the response means still running; otherwise stop polling
            String pollScript =
                "<script id=\"autoRefresh\">\n" +
                "(function(){\n" +
                "  function poll(){\n" +
                "    fetch(location.href)\n" +
                "      .then(function(r){return r.text();})\n" +
                "      .then(function(h){\n" +
                "        var tmp=document.createElement('div');\n" +
                "        tmp.innerHTML=h;\n" +
                "        var p=tmp.querySelector('#progressDiv');\n" +
                "        if(p) document.getElementById('progressDiv').innerHTML=p.innerHTML;\n" +
                "        if(tmp.querySelector('#autoRefresh')) setTimeout(poll,1500);\n" +
                "      })\n" +
                "      .catch(function(){setTimeout(poll,3000);});\n" +
                "  }\n" +
                "  document.addEventListener('visibilitychange',function(){\n" +
                "    if(!document.hidden) poll();\n" +
                "  });\n" +
                "  setTimeout(poll,1500);\n" +
                "})();\n" +
                "</script>\n";

            return taskHtml + pollScript;
        }
        return "";
    }

    @SuppressLint("DefaultLocale")
    private String doCancelImport(IHTTPSession session) {
        Map<String, String> pars = session.getParms();
        Log.e(TAG, "doCancelImport: " + pars.toString());
        if (pars.get("session") != null) {
            String s = Objects.requireNonNull(pars.get("session"));
            int id = Integer.parseInt(s);
            importTaskList.cancelTask(id);
            return String.format("<head>\n<meta http-equiv=\"Refresh\" content=\"0; URL=getImportTask?session=%d\" /></head><body></body>"
                    , id);
        }
        return "";
    }

    @SuppressLint("DefaultLocale")
    private void doImportADI(ImportTaskList.ImportTask task, LogFileImport logFileImport) {
        task.setStatus(ImportTaskList.ImportState.IMPORTING);
        task.importedCount = 0;

        try {
            // Quick pre-scan for the total record count so the progress percentage is correct
            task.count = logFileImport.countRecords();

            logFileImport.processRecords((record, index) -> {
                if (task.status == ImportTaskList.ImportState.CANCELED) return; // skip when the import is canceled

                QSLRecord qslRecord = new QSLRecord(record);
                task.processCount++;
                if (mainViewModel.databaseOpr.doInsertQSLData(qslRecord, new AfterInsertQSLData() {
                    @Override
                    public void doAfterInsert(boolean isInvalid, boolean isNewQSL) {
                        if (isInvalid) {
                            task.invalidCount++;
                            return;
                        }
                        if (isNewQSL) {
                            task.newCount++;
                        } else {
                            task.updateCount++;
                        }
                    }
                })) {
                    task.importedCount++;
                }
            });
        } catch (Exception e) {
            // Any failure ends the task, so its page stops showing it as running.
            Log.e(TAG, "doImportADI: import failed: " + e);
            task.errorMsg = "Import failed: " + escapeHtml(String.valueOf(e.getMessage()));
            if (task.status != ImportTaskList.ImportState.CANCELED) {
                task.setStatus(ImportTaskList.ImportState.FINISHED);
            }
            return;
        }

        // Show the malformed records here
        StringBuilder temp = new StringBuilder();
        if (logFileImport.getErrorCount() > 0) {
            temp.append("<table>");
            temp.append(String.format("<tr><th></th><th>%d malformed logs</th></tr>\n", logFileImport.getErrorCount()));
            for (int key : logFileImport.getErrorLines().keySet()) {
                temp.append(String.format("<tr><td><pre>%d</pre></td><td><pre >%s</pre></td></tr>\n"
                        , key, logFileImport.getErrorLines().get(key)));
            }

            temp.append("</table>");
        }

        task.errorMsg = temp.toString();
        if (task.status != ImportTaskList.ImportState.CANCELED) {
            task.setStatus(ImportTaskList.ImportState.FINISHED);
        }
        mainViewModel.databaseOpr.getQslDxccToMap(); // refresh worked zones
    }


    /**
     * Get config info
     *
     * @return config table content
     */
    private String getConfig() {
        Cursor cursor = mainViewModel.databaseOpr.getDb()
                .rawQuery("select KeyName, case when KeyName in ('icomPassword','wavelogApiKey','qrzApiKey')"
                        + " and Value <> '' then '(hidden)' else Value end as Value"
                        + " from config order by KeyName", null);
        return HtmlContext.ListTableContext(cursor, true, 4, false);
    }

    /**
     * Get worked callsigns: callsign, last time, band, wavelength, grid
     *
     * @return config table content
     */
    private String showQslCallsigns(IHTTPSession session) {
        String callsign = "";
        //Read query parameters
        Map<String, String> pars = session.getParms();
        if (pars.get("callsign") != null) {
            callsign = Objects.requireNonNull(pars.get("callsign"));
        }
        String where = String.format("%%%s%%", callsign);

        String html = String.format("<form >%s<input type=text name=callsign value=\"%s\">" +
                        "<input type=submit value=\"%s\"></form><br>\n"
                , GeneralVariables.getStringFromResource(R.string.html_callsign)
                , callsign
                , GeneralVariables.getStringFromResource(R.string.html_message_query));

		LogExt.d(TAG, "select q.[call] as callsign ,q.gridsquare,q.band||\"(\"||q.freq||\")\" as band \n" +
                        ",q.qso_date||\"-\"||q.time_on as last_time from QSLTable q \n" +
						" LEFT JOIN cqzoneList cl ON cl.grid =UPPER(SUBSTR(q.gridsquare,1,4)) \n"+
						//" LEFT JOIN countries ON callsigns.countryId = countries.id \n"+
                        "inner join QSLTable q2 ON q.id =q2.id \n" +
                        "where q.[call] like ?\n" +
                        "group by q.[call] ,q.gridsquare,q.freq ,q.qso_date,q.time_on,q.band\n" +
                        "HAVING q.qso_date||q.time_on =MAX(q2.qso_date||q2.time_on) \n" );
		try {
			Cursor cursor = mainViewModel.databaseOpr.getDb()
					.rawQuery("select q.[call] as callsign ,q.gridsquare,q.band||\"(\"||q.freq||\")\" as band \n" +
							",q.qso_date||\"-\"||q.time_on as last_time \n"+
							",cl.cqzone as cqzone \n"+
							" from QSLTable q \n" +
							" LEFT JOIN cqzoneList cl ON cl.grid =UPPER(SUBSTR(q.gridsquare,1,4)) \n"+
							//" LEFT JOIN countries ON callsigns.countryId = countries.id \n"+
							"inner join QSLTable q2 ON q.id =q2.id \n" +
							"where q.[call] like ?\n" +
							"group by q.[call] ,q.gridsquare,q.freq ,q.qso_date,q.time_on,q.band\n" +
							"HAVING q.qso_date||q.time_on =MAX(q2.qso_date||q2.time_on) \n", new String[]{where});
			return html + HtmlContext.ListTableContext(cursor, true, 3, false);
		} catch (Exception e) {
			Log.e("SQL_ERROR", "CQZone query failed: " + e.getMessage(), e);
		return html + "<br><b>⚠ Query error:</b><br>" + e.getMessage();
}	
		

    }

    /**
     * Get all table names
     *
     * @return html
     */
    private String getAllTableName() {
        Cursor cursor = mainViewModel.databaseOpr.getDb()
                .rawQuery("select * from sqlite_master where type='table' ORDER BY name", null); // [MODIFIED] BV6LC
        return HtmlContext.ListTableContext(cursor, true, 4, true);
    }

    @SuppressLint({"Range", "DefaultLocale"})
    private String getCallsignQTH(IHTTPSession session) {
        String callsign = "";
        String grid = "";
        //Read query parameters
        Map<String, String> pars = session.getParms();

        if (pars.get("callsign") != null) {
            callsign = Objects.requireNonNull(pars.get("callsign"));
        }
        if (pars.get("grid") != null) {
            grid = Objects.requireNonNull(pars.get("grid"));
        }
        String whereCallsign = String.format("%%%s%%", callsign.toUpperCase());
        String whereGrid = String.format("%%%s%%", grid.toUpperCase());
        Cursor cursor = html(mainViewModel.databaseOpr.getDb()
                .rawQuery("select callsign ,grid,updateTime from CallsignQTH where (callsign like ?) and (grid like ?)"
                        , new String[]{whereCallsign, whereGrid}));
        StringBuilder result = new StringBuilder();
        HtmlContext.tableBegin(result, true, 2, false).append("\n");

        result.append(String.format("<form >%s<input type=text name=callsign value=\"%s\"><br>\n" +
                        "%s<input type=text name=grid value=\"%s\">\n" +
                        "<input type=submit value=\"%s\"></form><br><br>\n"
                , GeneralVariables.getStringFromResource(R.string.html_callsign)
                , callsign
                , GeneralVariables.getStringFromResource(R.string.html_qsl_grid)
                , grid
                , GeneralVariables.getStringFromResource(R.string.html_message_query)));
        //Write column names
        HtmlContext.tableRowBegin(result).append("\n");
        HtmlContext.tableCellHeader(result
                , GeneralVariables.getStringFromResource(R.string.html_callsign)
                , GeneralVariables.getStringFromResource(R.string.html_qsl_grid)
                , GeneralVariables.getStringFromResource(R.string.html_distance)
                , GeneralVariables.getStringFromResource(R.string.html_update_time)
        ).append("\n");

        HtmlContext.tableRowEnd(result).append("\n");

        @SuppressLint("SimpleDateFormat") SimpleDateFormat formatTime = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        int order = 0;
        while (cursor.moveToNext()) {
            HtmlContext.tableRowBegin(result, true, order % 2 != 0);
            Date date = new Date(cursor.getLong(cursor.getColumnIndex("updateTime")));

            HtmlContext.tableCell(result
                    , cursor.getString(cursor.getColumnIndex("callsign"))
                    , cursor.getString(cursor.getColumnIndex("grid"))
                    , MaidenheadGrid.getDistStr(GeneralVariables.getMyMaidenhead4Grid()
                            , cursor.getString(cursor.getColumnIndex("grid")))
                    , formatTime.format(date)
            ).append("\n");
            HtmlContext.tableRowEnd(result).append("\n");
            order++;
        }
        HtmlContext.tableEnd(result).append("<br>\n");
        result.append(String.format("%d", order));
        cursor.close();
        return result.toString();
    }


    /**
     * Get followed callsigns, plus manual entry of followed callsigns (// [MODIFIED]) BVy6LC
     *
     * @return HTML
     */
    private String getFollowCallsigns() {
        Cursor cursor = html(mainViewModel.databaseOpr.getDb().rawQuery("select * from followCallsigns order by callsign", null)); // BV6LC sort by callsign
		cursor.moveToPosition(-1);
		StringBuilder result = new StringBuilder(); // add a section with a text box and a button that calls /addfollow /BV6LC

		result.append("<p>\n<form action=/addfollow/");
		result.append(String.format("  <label for=\"callsign\">%s:</label>\n",
									GeneralVariables.getStringFromResource(R.string.html_callsign)
									)
					 );
		result.append(String.format("  <input type=\"text\" id=\"callsign\" name=\"callsign\" placeholder=\"%s\">\n",
									 GeneralVariables.getStringFromResource(R.string.follow_callsign_data)
									)
					);
		result.append(String.format("  <input type=\"submit\" value=\"%s\">\n",
									  GeneralVariables.getStringFromResource(R.string.add_followcallsign)
									)
					);
		result.append("</p></form>\n");
        HtmlContext.tableBegin(result, true, 4, false).append("\n"); //BV6LC

        //Write column names
        HtmlContext.tableRowBegin(result).append("\n");
        for (int i = 0; i < cursor.getColumnCount(); i++) {
            HtmlContext.tableCellHeader(result
                    , GeneralVariables.getStringFromResource(R.string.html_callsign)
                    , GeneralVariables.getStringFromResource(R.string.html_country)               //BV6LC 
					, GeneralVariables.getStringFromResource(R.string.html_operation)).append("\n"); //BV6LC
        }
        HtmlContext.tableRowEnd(result).append("\n");
        int order = 0;
        while (cursor.moveToNext()) {
            HtmlContext.tableRowBegin(result, true, order % 2 != 0).append("\n");
            for (int i = 0; i < cursor.getColumnCount(); i++) {
				HtmlContext.tableCell(result
                        , String.format("<div style='text-align:left;'>%s</div>",cursor.getString(i)) //[MODIFIED] BV6LC
						, String.format("%s",GeneralVariables.getCountryByCallsign(cursor.getString(i)))
                        , String.format("<a href=\"/delfollow/%s\">%s</a>"
                                , java.net.URLEncoder.encode(cursor.getString(i).replace("/", "_"), java.nio.charset.StandardCharsets.UTF_8)
                                , GeneralVariables.getStringFromResource(R.string.html_delete))
                ).append("\n");
            }
            HtmlContext.tableRowEnd(result).append("\n");
            order++;
        }
        HtmlContext.tableEnd(result).append("\n");
        cursor.close();
        return result.toString();
    }

    /**
     * Delete a followed callsign
     *
     * @param callsign followed callsign
     */
    private void deleteFollowCallSign(String callsign) {
        mainViewModel.databaseOpr.getDb().execSQL("delete from followCallsigns where callsign=?", new String[]{callsign});
        // The decoder checks the in-memory list, not the table.
        synchronized (GeneralVariables.followCallsign) { GeneralVariables.followCallsign.remove(callsign); }
    }
	/* BV6LC
     * Manually add a followed callsign
     *
     * @param callsign followed callsign
    */
    private String addFollowCallSign(IHTTPSession session) 
	{
		try {
			String callsign = "";
			Map<String, String> queryParams = session.getParms();  // define queryParams
			//Check whether the form has a "callsign" field
            if (queryParams.containsKey("callsign"))
				{
					callsign = queryParams.get("callsign").toUpperCase(); ;// value of input name="callsign"
					if (!callsign.isEmpty()) 
						{
						 // INSERT OR IGNORE off this thread, and the in-memory list the decoder checks.
						 mainViewModel.addFollowCallsign(callsign);
						}
				}
			return "Added";
			}
			catch (Exception e)
			{
			return "Insert failed, error: " + e.getMessage();
			}
    }

    private void deleteQSLByMonth(String month) {
        // The QSL table page links both months (YYYYMM) and single days (YYYYMMDD) here.
        mainViewModel.databaseOpr.getDb().execSQL("delete from QSLTable where SUBSTR(qso_date,1,?)=? \n"
                , new String[]{String.valueOf(month.length()), month});
    }


    /**
     * Query worked callsigns
     *
     * @return HTML
     */
    @SuppressLint("Range")
    private String getQSLCallsigns() {
        Cursor cursor = html(mainViewModel.databaseOpr.getDb().rawQuery(
                "select * from QslCallsigns order by ID desc", null));
		cursor.moveToPosition(-1);
				
        StringBuilder result = new StringBuilder();
        HtmlContext.tableBegin(result, false, 0, true).append("\n");

        //Write column names
        HtmlContext.tableRowBegin(result).append("\n");
        HtmlContext.tableCellHeader(result
                , GeneralVariables.getStringFromResource(R.string.html_qsl_start_time)
                , GeneralVariables.getStringFromResource(R.string.html_qsl_end_time)
                , GeneralVariables.getStringFromResource(R.string.html_callsign)
                , GeneralVariables.getStringFromResource(R.string.html_qsl_mode)
                , GeneralVariables.getStringFromResource(R.string.html_qsl_grid)
                , GeneralVariables.getStringFromResource(R.string.html_qsl_band)
                , GeneralVariables.getStringFromResource(R.string.html_qsl_freq)
                , GeneralVariables.getStringFromResource(R.string.html_qsl_manual_confirmation)
                , GeneralVariables.getStringFromResource(R.string.html_qsl_lotw_confirmation)
                , GeneralVariables.getStringFromResource(R.string.html_qsl_data_source)
                , GeneralVariables.getStringFromResource(R.string.html_operation)).append("\n");
        HtmlContext.tableRowEnd(result).append("\n");
        int order = 0;
        while (cursor.moveToNext()) {
            HtmlContext.tableRowBegin(result, true, order % 2 != 0);
            HtmlContext.tableCell(result
                    , cursor.getString(cursor.getColumnIndex("startTime"))
                    , cursor.getString(cursor.getColumnIndex("finishTime"))
                    , cursor.getString(cursor.getColumnIndex("callsign"))
                    , cursor.getString(cursor.getColumnIndex("mode"))
                    , cursor.getString(cursor.getColumnIndex("grid"))
                    , cursor.getString(cursor.getColumnIndex("band"))
                    , cursor.getString(cursor.getColumnIndex("band_i")) + "Hz"
                    , (cursor.getInt(cursor.getColumnIndex("isQSL")) == 1)
                            ? "<font color=green>√</font>" : "<font color=red>×</font>"
                    , (cursor.getInt(cursor.getColumnIndex("isLotW_QSL")) == 1)
                            ? "<font color=green>√</font>" : "<font color=red>×</font>"
                    , (cursor.getInt(cursor.getColumnIndex("isLotW_import")) == 1)
                            ? GeneralVariables.getStringFromResource(R.string.html_qsl_import_data_from_external)
                            : GeneralVariables.getStringFromResource(R.string.html_qsl_native_data)
                    , String.format("<a href=/delQslCallsign/%s>%s</a>"
                            , cursor.getString(cursor.getColumnIndex("ID"))
                            , GeneralVariables.getStringFromResource(R.string.html_delete))).append("\n");
            HtmlContext.tableRowEnd(result).append("\n");
            order++;
        }
        HtmlContext.tableEnd(result).append("\n");
        cursor.close();
        return result.toString();
    }

    private void deleteQSLCallSign(String callsign) {
        mainViewModel.databaseOpr.getDb().execSQL("delete from QslCallsigns where id=?", new String[]{callsign});
    }

    /**
     * Show the callsign-to-grid map
     *
     * @return html
     */
    @SuppressLint("DefaultLocale")
    private String showCallGridList() {
        StringBuilder result = new StringBuilder();
        result.append("<script language=\"JavaScript\">\n" +
                "function myrefresh(){\n" +
                "window.location.reload();\n" +
                "}\n" +
                "setTimeout('myrefresh()',5000); // reload every 5 s (value in ms)\n" +
                "</script>");
        result.append(String.format(GeneralVariables.getStringFromResource(R.string.html_callsign_grid_total)
                , GeneralVariables.callsignAndGrids.size()));
        HtmlContext.tableBegin(result, true, 1, false);
        HtmlContext.tableRowBegin(result);
        result.append(String.format("<th>%s</th>", GeneralVariables.getStringFromResource(R.string.html_callsign)));
        result.append(String.format("<th>%s</th>", GeneralVariables.getStringFromResource(R.string.html_qsl_grid)));
        HtmlContext.tableRowEnd(result).append("\n");

        result.append(GeneralVariables.getCallsignAndGridToHTML());
        HtmlContext.tableEnd(result).append("<br>\n");

        return result.toString();
    }

    /**
     * Show debug info
     *
     * @return html
     */
    @SuppressLint("DefaultLocale")
    private String showDebug() {
        StringBuilder result = new StringBuilder();
        result.append("<script language=\"JavaScript\">\n" +
                "function myrefresh(){\n" +
                "window.location.reload();\n" +
                "}\n" +
                "setTimeout('myrefresh()',5000);\n " +////refresh every 5 s (value in ms)\n" +
                "</script>");

        HtmlContext.tableBegin(result, true, 5, false).append("\n");

        HtmlContext.tableRowBegin(result);
        HtmlContext.tableCellHeader(result
                , GeneralVariables.getStringFromResource(R.string.html_variable)
                , GeneralVariables.getStringFromResource(R.string.html_value)).append("\n");

        HtmlContext.tableKeyRow(result, false, "UTC"
                , UtcTimer.getTimeStr(mainViewModel.timerSec.getValue()));

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_my_callsign)
                , GeneralVariables.myCallsign);

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_my_grid)
                , GeneralVariables.getMyMaidenheadGrid());

        HtmlContext.tableKeyRow(result, true//max cached messages
                , GeneralVariables.getStringFromResource(R.string.html_max_message_cache)
                , String.format("%d", GeneralVariables.MESSAGE_COUNT));

        HtmlContext.tableKeyRow(result, false//volume
                , GeneralVariables.getStringFromResource(R.string.signal_strength)
                , String.format("%.0f%%\n", GeneralVariables.volumePercent * 100f));


        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_audio_bits)
                , GeneralVariables.audioOutput32Bit ?
                        GeneralVariables.getStringFromResource(R.string.audio32_bit)
                        : GeneralVariables.getStringFromResource(R.string.audio16_bit));

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_audio_rate)
                , String.format("%dHz", GeneralVariables.audioSampleRate));

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_decodes_in_this_cycle)
                , String.format("%d", mainViewModel.currentDecodeCount));

        //HtmlContext.tableKeyRow(result, false
        //        , GeneralVariables.getStringFromResource(R.string.decode_mode_text)
        //        , GeneralVariables.deepDecodeMode
        //                ? GeneralVariables.getStringFromResource(R.string.deep_mode)
						
		HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.decode_mode_text)
                , String.format("%d", GeneralVariables.deepDecodeMode)
                        );				


        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_total_number_of_decodes)
                , String.format("%d", mainViewModel.ft8Messages.size()));

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_in_recording_state)
                , Boolean.TRUE.equals(mainViewModel.mutableIsRecording.getValue())
                        ? GeneralVariables.getStringFromResource(R.string.html_recording)
                        : GeneralVariables.getStringFromResource(R.string.html_no_recording));

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_time_consuming_for_this_decoding)
                , String.format(GeneralVariables.getStringFromResource(R.string.html_milliseconds)
                        , mainViewModel.getDecodeDurationMs().getValue() ));

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_average_delay_time_of_this_cycle)
                , String.format(GeneralVariables.getStringFromResource(R.string.html_seconds)
                        , mainViewModel.mutableTimerOffset.getValue()));

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_sound_frequency)
                , String.format("%.0fHz", GeneralVariables.getBaseFrequency()));

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_transmission_delay_time)
                , String.format(GeneralVariables.getStringFromResource(R.string.html_milliseconds)
                        , GeneralVariables.transmitDelay));

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_launch_supervision)
                , String.format(GeneralVariables.getStringFromResource(R.string.html_milliseconds)
                        , GeneralVariables.launchSupervision));

		long ms = GeneralVariables.launchSupervisionCount();
		// Convert to seconds first
		long totalSeconds = ms / 1000;
		// days
		long days = totalSeconds / (24 * 3600);	
		// hours
		long hours = (totalSeconds % (24 * 3600)) / 3600;
		// minutes
		long minutes = (totalSeconds % 3600) / 60;
		// seconds
		long seconds = totalSeconds % 60;
		// Format as "Xd HHh MMm SSs"
		String formattedRunTime = String.format(
				Locale.getDefault(),
				"%dd %02dh %02dm %02ds",
				days, hours, minutes, seconds
		);

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_automatic_program_run_time)
                , String.format(GeneralVariables.getStringFromResource(R.string.html_dHHMMSS)
                        , days,hours,minutes, seconds));
		
		/*
		HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_automatic_program_run_time)
                , String.format("%s"
                        , formattedRunTime));*/
		

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_no_reply_limit)
                , GeneralVariables.noReplyLimit);

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_no_reply_count)
                , GeneralVariables.noReplyCount);

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.follow_cq)
                , String.valueOf(GeneralVariables.autoFollowCQ));


        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_target_callsign)
                , (mainViewModel.ft8TransmitSignal.mutableToCallsign.getValue() != null)
                        ? mainViewModel.ft8TransmitSignal.mutableToCallsign.getValue().callsign : "");

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_sequential)
                , mainViewModel.ft8TransmitSignal.sequential);

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.synFrequency)
                , String.valueOf(GeneralVariables.synFrequency));

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.tran_delay)
                , GeneralVariables.transmitDelay);

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.ptt_delay)
                , GeneralVariables.pttDelay);

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.rig_name)
                , RigNameList.getInstance(
                        GeneralVariables.getMainContext()).getRigNameByIndex(GeneralVariables.modelNo).modelName);

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_mark_message)
                , String.format("%s", mainViewModel.markMessage
                        ? GeneralVariables.getStringFromResource(R.string.html_marking_message)
                        : GeneralVariables.getStringFromResource(R.string.html_do_not_mark_message)));

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_operation_mode)
                , ControlMode.getControlModeStr(GeneralVariables.controlMode));

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_civ_address)
                , String.format("0x%2X", GeneralVariables.civAddress));

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_baud_rate)
                , GeneralVariables.baudRate);

        result.append("<tr>");
        result.append("<td class=\"default\" >");
        result.append(GeneralVariables.getStringFromResource(R.string.html_available_serial_ports));
        result.append("</td>\n");
        result.append("<td class=\"default\" >");
        if (mainViewModel.mutableSerialPorts != null) {
            if (mainViewModel.mutableSerialPorts.getValue().size() == 0) {
                result.append("-");
            }
        }
        for (CableSerialPort.SerialPort serialPort : Objects.requireNonNull(mainViewModel.mutableSerialPorts.getValue())) {
            result.append(serialPort.information()).append("<br>\n");
        }
        result.append("</td>");
        result.append("</tr>\n");


        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_instruction_set)
                , (mainViewModel.baseRig != null) ? mainViewModel.baseRig.getName() : "-");

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_connect_mode)
                , (GeneralVariables.controlMode == ControlMode.VOX) ? "-"
                        : ConnectMode.getModeStr(GeneralVariables.connectMode));

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_baud_rate)
                , GeneralVariables.baudRate);

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_carrier_frequency_band)
                , GeneralVariables.getBandString());

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_radio_frequency)
                , (mainViewModel.baseRig != null)
                        ? BaseRigOperation.getFrequencyStr(mainViewModel.baseRig.getFreq()) : "-");

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.html_flex_max_rf_power)
                , String.format("%d W", GeneralVariables.flexMaxRfPower));

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.html_atu_tune_power)
                , String.format("%d W", GeneralVariables.flexMaxTunePower));

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.be_excluded_callsigns)
                , GeneralVariables.getExcludeCallsigns());

        HtmlContext.tableKeyRow(result, true
                , GeneralVariables.getStringFromResource(R.string.config_save_swl)
                , String.valueOf(GeneralVariables.saveSWLMessage));

        HtmlContext.tableKeyRow(result, false
                , GeneralVariables.getStringFromResource(R.string.config_save_swl_qso)
                , String.valueOf(GeneralVariables.saveSWL_QSO));

        HtmlContext.tableEnd(result).append("<br>\n");

        HtmlContext.tableBegin(result, false, 0, true).append("\n");
        result.append(String.format("<tr><th>%s</th></tr>\n"
                , String.format(GeneralVariables.getStringFromResource(R.string.html_successful_callsign)
                        , GeneralVariables.getBandString())));

        result.append("<tr><td class=\"default\" >");
        for (int i = 0; i < GeneralVariables.QSL_Callsign_list.size(); i++) {
            result.append(GeneralVariables.QSL_Callsign_list.get(i));
            result.append(",&nbsp;");
            if (((i + 1) % 10) == 0) {
                result.append("</td></tr><tr><td class=\"default\" >\n");
            }
        }
        result.append("</td></tr>\n");
        HtmlContext.tableEnd(result).append("<br>\n");

        HtmlContext.tableBegin(result, false, 0, true).append("\n");
        result.append(String.format("<tr><th>%s</th></tr>\n"
                , GeneralVariables.getStringFromResource(R.string.html_tracking_callsign)));

        result.append("<tr><td class=\"default\" >");
        synchronized (GeneralVariables.followCallsign) {
            for (int i = 0; i < GeneralVariables.followCallsign.size(); i++) {
                result.append(GeneralVariables.followCallsign.get(i));
                result.append(",&nbsp;");
                if (((i + 1) % 10) == 0) {
                    result.append("</td></tr><tr><td class=\"default\" >\n");
                }
            }
        }
        result.append("</td></tr>\n");
        HtmlContext.tableEnd(result).append("\n");

        HtmlContext.tableBegin(result, false, 0, true).append("\n");
        result.append(String.format("<tr><th>%s</th></tr>\n"
                , GeneralVariables.getStringFromResource(R.string.html_tracking_qso_information)));

        result.append("<tr><td class=\"default\" >");
        result.append(GeneralVariables.qslRecordList.toHTML());
        result.append("</td></tr>\n");
        HtmlContext.tableEnd(result).append("\n");

        return result.toString();
    }

/**
     * Show live messages
     *
     * @return html
     */
    @SuppressLint("DefaultLocale")
    private String monitor(IHTTPSession session) {
		
		String SSEIp=GeneralVariables.getLocalIpAddress();
		
        StringBuilder result = new StringBuilder();
        result.append( GeneralVariables.sseServer.SSEClient() );
		
        //HtmlContext.tableKeyRow(result, false, "UTC"

        return result.toString();
    }

    /**
     * Show the callsign hash table
     *
     * @return html
     */
    private String showCallsignHash() {
        StringBuilder result = new StringBuilder();
        result.append("<script language=\"JavaScript\">\n" +
                "function myrefresh(){\n" +
                "window.location.reload();\n" +
                "}\n" +
                "setTimeout('myrefresh()',5000); // reload every 5 s (value in ms)\n" +
                "</script>");
        HtmlContext.tableBegin(result, true, 3, false).append("\n");
        HtmlContext.tableRowBegin(result);
        //Header
        HtmlContext.tableCellHeader(result, GeneralVariables.getStringFromResource(R.string.html_callsign)
                , GeneralVariables.getStringFromResource(R.string.html_hash_value));

        HtmlContext.tableRowEnd(result).append("\n");


        int order = 0;
        for (Map.Entry<Long, String> entry : Ft8Message.hashList.entrySet()) {
            HtmlContext.tableRowBegin(result, false, (order / 3) % 2 != 0);

            HtmlContext.tableCell(result, entry.getValue());
            HtmlContext.tableCell(result, String.format(" 0x%x ", entry.getKey()));
            HtmlContext.tableRowEnd(result).append("\n");

            order++;
        }
        HtmlContext.tableEnd(result).append("\n");

        return result.toString();
    }

    /** SWL messages as a CSV or text download, filtered like the message page. */
    @SuppressLint("Range")
    private Response exportSWLMessage(LogQuery q) {
        Cursor cursor = mainViewModel.databaseOpr.getDb().rawQuery(
                "select * from SWLMessages where ((CALL_TO LIKE ?)OR(CALL_FROM LIKE ?)) " +
                        dateFilter("UTC", q.startDate, q.endDate) +
                        " order by ID "
                , new String[]{q.like, q.like});

        StringBuilder result = new StringBuilder();
        String formatStr = q.exportFile.equalsIgnoreCase("CSV")
                ? "%s,%.3f,Rx,%s,%d,%.1f,%d,%s\n"
                : "%s %12.3f Rx %s %6d %4.1f %4d %s\n";

        while (cursor.moveToNext()) {
            String utcTime = cursor.getString(cursor.getColumnIndex("UTC"));
            int dB = cursor.getInt(cursor.getColumnIndex("SNR"));
            float dt = cursor.getFloat(cursor.getColumnIndex("TIME_SEC"));
            int freq = cursor.getInt(cursor.getColumnIndex("FREQ"));
            String callTo = cursor.getString(cursor.getColumnIndex("CALL_TO"));
            String protocol = cursor.getString(cursor.getColumnIndex("Protocol"));
            String callFrom = cursor.getString(cursor.getColumnIndex("CALL_FROM"));
            String extra = cursor.getString(cursor.getColumnIndex("EXTRAL"));
            long band = cursor.getLong(cursor.getColumnIndex("BAND"));

            result.append(String.format(formatStr
                    , utcTime, (band / 1000f / 1000f), protocol, dB, dt, freq, String.format("%s %s %s", callTo, callFrom, extra)));
        }
        cursor.close();
        return attachment(exportFileName("message", q), result.toString());
    }

    /**
     * Query the SWL message table
     *
     * @return html
     */
    @SuppressLint({"DefaultLocale", "Range"})
    private Response getMessages(IHTTPSession session) {
        StringBuilder result = new StringBuilder();
        LogQuery q = new LogQuery(session);

        //Export to file
        if (q.exportFile.equalsIgnoreCase("CSV")
                || q.exportFile.equalsIgnoreCase("TXT")) {
            return exportSWLMessage(q);
        }

        HtmlContext.tableBegin(result, false, 0, true).append("\n");
        HtmlContext.tableRowBegin(result).append("<td>");


        result.append(String.format("<a href=\"message?callsign=%s&start_date=%s&end_date=%s&exportFile=csv\">%s</a>" +
                        " , <a href=\"message?callsign=%s&start_date=%s&end_date=%s&exportFile=txt\">%s</a><br>"
                , q.callsign, q.startDate, q.endDate, GeneralVariables.getStringFromResource(R.string.html_export_csv)
                , q.callsign, q.startDate, q.endDate, GeneralVariables.getStringFromResource(R.string.html_export_text)));

        Cursor cursor = pageRows(q, "SWLMessages", "((CALL_TO LIKE ?)OR(CALL_FROM LIKE ?))", dateFilter("UTC", q.startDate, q.endDate), "ID");

        searchForm(result, q);
        pager(result, "message", q, "");
        result.append("</form>\n");
        result.append("</td>");
        HtmlContext.tableRowEnd(result);
        HtmlContext.tableEnd(result).append("\n");


        HtmlContext.tableBegin(result, false, true).append("\n");
        HtmlContext.tableRowBegin(result).append("\n");
        HtmlContext.tableCellHeader(result, "No.");
        HtmlContext.tableCellHeader(result, GeneralVariables.getStringFromResource(R.string.html_protocol));
        HtmlContext.tableCellHeader(result, "i3.n3", "UTC", "dB", "Δt");
        HtmlContext.tableCellHeader(result, GeneralVariables.getStringFromResource(R.string.html_qsl_freq));
        HtmlContext.tableCellHeader(result, GeneralVariables.getStringFromResource(R.string.message));
        HtmlContext.tableCellHeader(result, GeneralVariables.getStringFromResource(R.string.html_carrier_frequency_band)).append("\n");
        HtmlContext.tableRowEnd(result).append("\n");


        int order = 0;
        while (cursor.moveToNext()) {
            HtmlContext.tableRowBegin(result, true, order % 2 != 0);

            int i3 = cursor.getInt(cursor.getColumnIndex("I3"));
            int n3 = cursor.getInt(cursor.getColumnIndex("N3"));
            String utcTime = cursor.getString(cursor.getColumnIndex("UTC"));
            int dB = cursor.getInt(cursor.getColumnIndex("SNR"));
            float dt = cursor.getFloat(cursor.getColumnIndex("TIME_SEC"));
            int freq = cursor.getInt(cursor.getColumnIndex("FREQ"));
            String protocol = cursor.getString(cursor.getColumnIndex("Protocol"));
            String callTo = cursor.getString(cursor.getColumnIndex("CALL_TO"));
            String callFrom = cursor.getString(cursor.getColumnIndex("CALL_FROM"));
            String extra = cursor.getString(cursor.getColumnIndex("EXTRAL"));
            long band = cursor.getLong(cursor.getColumnIndex("BAND"));

            HtmlContext.tableCell(result, String.format("%d", order + 1 + q.pageSize * (q.page - 1)));
            HtmlContext.tableCell(result, protocol, Ft8Message.getCommandInfoByI3N3(i3, n3));
            HtmlContext.tableCell(result, utcTime);
            HtmlContext.tableCell(result, String.format("%d", dB));
            HtmlContext.tableCell(result, String.format("%.1f", dt));
            HtmlContext.tableCell(result, String.format("%dHz", freq));
            HtmlContext.tableCell(result, "<b>" + callsignLink("message", q.pageSize, callTo) + "&nbsp;&nbsp;"
                    + callsignLink("message", q.pageSize, callFrom) + "&nbsp;&nbsp;" + extra + "</b>");
            HtmlContext.tableCell(result, BaseRigOperation.getFrequencyStr(band)).append("\n");
            HtmlContext.tableRowEnd(result).append("\n");

            order++;
        }
        cursor.close();
        HtmlContext.tableEnd(result).append("<br>\n");


        return Response.newFixedLengthResponse(HtmlContext.HTML_STRING(result.toString()));

    }


    /**
     * Query the SWL log
     *
     * @param session session
     * @return html
     */
    @SuppressLint({"DefaultLocale", "Range"})
    private Response getSWLQsoMessages(IHTTPSession session) {
        StringBuilder result = new StringBuilder();
        LogQuery q = new LogQuery(session);

        //Export to file
        if (q.exportFile.equalsIgnoreCase("ADI")) {
            return exportAdif("swl_qso", "SWLQSOTable", q, dateFilter("qso_date_off", q.startDate, q.endDate), true);
        }

        HtmlContext.tableBegin(result, false, 0, true).append("\n");
        HtmlContext.tableRowBegin(result).append("\n");
        result.append("<td>");

        result.append(String.format("<a href=\"QSOSWLMSG?callsign=%s&start_date=%s&end_date=%s&exportFile=adi\">%s</a>"
                , q.callsign, q.startDate, q.endDate, GeneralVariables.getStringFromResource(R.string.html_export_adi)));

        Cursor cursor = pageRows(q, "SWLQSOTable", "(([call] LIKE ?)OR(station_callsign LIKE ?))", dateFilter("qso_date_off", q.startDate, q.endDate), "qso_date desc,time_on desc");

        searchForm(result, q);
        pager(result, "QSOSWLMSG", q, "");
        result.append("</form>\n");

        result.append("</td>");
        HtmlContext.tableRowEnd(result);
        HtmlContext.tableEnd(result).append("\n");

        HtmlContext.tableBegin(result, false, true).append("\n");

        HtmlContext.tableRowBegin(result);
        HtmlContext.tableCellHeader(result, "No."
                        , GeneralVariables.getStringFromResource(R.string.html_callsign)//"call"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_grid)//"gridsquare"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_mode)//"mode"
                        , GeneralVariables.getStringFromResource(R.string.html_rst_sent)//"rst_sent"
                        , GeneralVariables.getStringFromResource(R.string.html_rst_rcvd)//"rst_rcvd"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_start_day)//"qso date"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_start_time)//"time_on"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_end_date)//qso date off
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_end_time)//"time_off"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_band)//"band"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_freq)//"freq"
                        , GeneralVariables.getStringFromResource(R.string.html_callsign)//"station_callsign"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_grid)//"my_gridsquare"
                        , "Operator"//"my_gridsquare"
                        , GeneralVariables.getStringFromResource(R.string.html_comment))//"comment")
                .append("\n");
        HtmlContext.tableRowEnd(result).append("\n");
        int order = 0;
        while (cursor.moveToNext()) {
            HtmlContext.tableRowBegin(result, true, order % 2 != 0).append("\n");

            String call = cursor.getString(cursor.getColumnIndex("call"));
            String gridsquare = cursor.getString(cursor.getColumnIndex("gridsquare"));
            String mode = cursor.getString(cursor.getColumnIndex("mode"));
            String rst_sent = cursor.getString(cursor.getColumnIndex("rst_sent"));
            String rst_rcvd = cursor.getString(cursor.getColumnIndex("rst_rcvd"));
            String qso_date = cursor.getString(cursor.getColumnIndex("qso_date"));
            String time_on = cursor.getString(cursor.getColumnIndex("time_on"));
            String qso_date_off = cursor.getString(cursor.getColumnIndex("qso_date_off"));
            String time_off = cursor.getString(cursor.getColumnIndex("time_off"));
            String band = cursor.getString(cursor.getColumnIndex("band"));
            String freq = cursor.getString(cursor.getColumnIndex("freq"));
            String station_callsign = cursor.getString(cursor.getColumnIndex("station_callsign"));
            String my_gridsquare = cursor.getString(cursor.getColumnIndex("my_gridsquare"));
            String operator = cursor.getString(cursor.getColumnIndex("operator"));
            String comment = cursor.getString(cursor.getColumnIndex("comment"));


            //Build one table row
            HtmlContext.tableCell(result, String.format("%d", order + 1 + q.pageSize * (q.page - 1)));
            HtmlContext.tableCell(result, callsignLink("QSOSWLMSG", q.pageSize, call));
            HtmlContext.tableCell(result, gridsquare == null ? "" : gridsquare);
            HtmlContext.tableCell(result, mode, rst_sent, rst_rcvd, qso_date, time_on, qso_date_off, time_off);
            HtmlContext.tableCell(result, band, freq);
            HtmlContext.tableCell(result, callsignLink("QSOSWLMSG", q.pageSize, station_callsign));

            HtmlContext.tableCell(result, my_gridsquare == null ? "" : my_gridsquare);
            HtmlContext.tableCell(result, operator == null ? "" : operator, comment).append("\n");
            HtmlContext.tableRowEnd(result).append("\n");
            order++;
        }
        cursor.close();
        HtmlContext.tableEnd(result).append("<br>\n");

        return Response.newFixedLengthResponse(HtmlContext.HTML_STRING(result.toString()));
    }

    /** ADIF download of a QSO table, filtered like its log page by callsign and the page's extra WHERE terms. */
    private Response exportAdif(String prefix, String table, LogQuery q, String where, boolean isSWL) {
        Cursor cursor = mainViewModel.databaseOpr.getDb().rawQuery(
                "select * from " + table + " where (([call] LIKE ?)OR(station_callsign LIKE ?)) " +
                        where +
                        " order by qso_date desc,time_on desc ", new String[]{q.like, q.like});
        return attachment(exportFileName(prefix, q), mainViewModel.databaseOpr.downQSLTable(cursor, isSWL));
    }

    /**
     * Query the QSO log
     *
     * @param session session
     * @return html
     */
    @SuppressLint({"DefaultLocale", "Range"})
    private Response getQsoLogs(IHTTPSession session) {
        StringBuilder result = new StringBuilder();
        String qIsQSL = "";
        String qIsImported = "";
        LogQuery q = new LogQuery(session);
        // Both go into the SQL unquoted, so accept only the two flag values.
        if ("0".equals(q.pars.get("QSL")) || "1".equals(q.pars.get("QSL"))) {
            qIsQSL = q.pars.get("QSL");
        }
        if ("0".equals(q.pars.get("Imported")) || "1".equals(q.pars.get("Imported"))) {
            qIsImported = q.pars.get("Imported");
        }
        String sotaSummit = "";
        if (q.pars.get("sotaSummit") != null) {
            sotaSummit = Objects.requireNonNull(q.pars.get("sotaSummit")).toUpperCase();
        }

        // JS function: prompt for the summit reference, read the current query filters, build the export URL
        // Uses button type=button so it is not affected by onchange=form.submit()
        result.append("<script>\n" +
                "function _qsoLogsBase() {\n" +
                "  var f = document.querySelector('form');\n" +
                "  var c = f.elements['callsign'] ? f.elements['callsign'].value : '';\n" +
                "  var sd = f.elements['start_date'] ? f.elements['start_date'].value : '';\n" +
                "  var ed = f.elements['end_date'] ? f.elements['end_date'].value : '';\n" +
                "  var qsl = '', imp = '';\n" +
                "  f.querySelectorAll('input[name=\"QSL\"]').forEach(function(e){ if(e.checked) qsl=e.value; });\n" +
                "  f.querySelectorAll('input[name=\"Imported\"]').forEach(function(e){ if(e.checked) imp=e.value; });\n" +
                "  return 'QSOLogs?callsign='+encodeURIComponent(c)+'&start_date='+encodeURIComponent(sd)+'&end_date='+encodeURIComponent(ed)+'&QSL='+encodeURIComponent(qsl)+'&Imported='+encodeURIComponent(imp);\n" +
                "}\n" +
                "function exportAdifFromLogs() {\n" +
                "  window.location.href = _qsoLogsBase() + '&exportFile=ADI';\n" +
                "}\n" +
                "function exportSotaFromLogs() {\n" +
                "  var s = prompt('SOTA Summit (e.g. BV/NT-032):', '');\n" +
                "  if (s === null || s.trim() === '') return;\n" +
                "  window.location.href = _qsoLogsBase() + '&sotaSummit=' + encodeURIComponent(s.trim()) + '&exportFile=SOTA';\n" +
                "}\n" +
                "</script>\n");
        result.append("<form >\n");
        HtmlContext.tableBegin(result, false, 0, true).append("\n");
        HtmlContext.tableRowBegin(result).append("<td>");
        StringBuilder dateSql = new StringBuilder(dateFilter("qso_date_off", q.startDate, q.endDate));
        if (!qIsQSL.equals("")) {
            dateSql.append(String.format(" AND ((isQSl = %s) %s (isLotW_QSL = %s))"
                    , qIsQSL, qIsQSL.equals("1") ? "OR" : "AND", qIsQSL));
        }
        if (!qIsImported.equals("")) {
            dateSql.append(String.format(" AND (isLotW_import = %s)", qIsImported));
        }


        //Export to file
        if (q.exportFile.equalsIgnoreCase("ADI")) {
            return exportAdif("qso_log", "QSLTable", q, dateSql.toString(), false);
        }
        if (q.exportFile.equalsIgnoreCase("SOTA")) {
            return exportSotaCsv(sotaSummit, q.callsign, q.startDate, q.endDate, dateSql.toString());
        }

        Cursor cursor = pageRows(q, "QSLTable", "(([call] LIKE ?)OR(station_callsign LIKE ?))", dateSql.toString(), "qso_date desc,time_on desc");

        //Query and page size settings
        result.append("</td>");
        HtmlContext.tableRowEnd(result);
        HtmlContext.tableRowBegin(result).append("<td>\n");

        result.append(String.format("%s , %s" +
                        "<input type=number name=pageSize style=\"width:80px\" value=%d>" +//page number and page size
                        "&nbsp;&nbsp;<input type=submit value=\"%s\"><br>\n" +
                        "<br>\n%s&nbsp;<input type=text name=callsign value=\"%s\">" +//callsign
                        "\n%s&nbsp;<input type=date name=\"start_date\" value=\"%s\" onchange=\"javascript:form.submit();\">" +//start date
                        "\n%s&nbsp;<input type=date name=end_date value=\"%s\" onchange=\"javascript:form.submit();\">\n" +//end date
                        " </td></tr></table>\n" +
                        " <table bgcolor=#a1a1a1 border=\"0\" cellpadding=\"0\" cellspacing=\"0\">\n" +
                        "<tr><td class=\"default\">\n" +

                        "<fieldset onclick=\"javascript:form.submit();\"> \n" +
                        "    <legend>QSL</legend>" +
                        "<div>\n" +
                        "<input type=\"radio\" name=\"QSL\" value=\"\" %s/>\n" +
                        "<label >" + GeneralVariables.getStringFromResource(R.string.html_qso_all) + "</label>\n" +
                        "<input type=\"radio\" name=\"QSL\" value=\"0\" %s />\n" +
                        "<label >" + GeneralVariables.getStringFromResource(R.string.html_qso_unconfirmed) + "</label>\n" +
                        "<input type=\"radio\" name=\"QSL\" value=\"1\" %s />\n" +
                        "<label >" + GeneralVariables.getStringFromResource(R.string.html_qso_confirmed) + "</label>\n" +
                        "</div>" +
                        "</fieldset>\n" +
                        "</td> <td class=\"default\">\n" +
                        "<fieldset onclick=\"javascript:form.submit();\"> \n" +
                        "    <legend>" + GeneralVariables.getStringFromResource(R.string.html_qso_source) + "</legend>" +
                        "<div>\n" +
                        "      <input type=\"radio\" name=\"Imported\" value=\"\" %s />\n" +
                        "      <label >" + GeneralVariables.getStringFromResource(R.string.html_qso_all) + "</label>\n" +
                        "      <input type=\"radio\" name=\"Imported\" value=\"0\" %s />\n" +
                        "      <label >" + GeneralVariables.getStringFromResource(R.string.html_qso_raw_log) + "</label>\n" +
                        "      <input type=\"radio\" name=\"Imported\" value=\"1\" %s />\n" +
                        "      <label >" + GeneralVariables.getStringFromResource(R.string.html_qso_external_logs) + "</label>\n" +
                        "    </div>" +
                        "</fieldset>" +
                        "</td>" +
                        "<td class=\"default\">" +
                        "<fieldset>\n" +
                        "<legend>Export</legend>" +
                        "<div>\n" +
                        "<button type=\"button\" onclick=\"exportAdifFromLogs()\">" +
                        GeneralVariables.getStringFromResource(R.string.html_export_adi) +
                        "</button>\n" +
                        "&nbsp;" +
                        "<button type=\"button\" onclick=\"exportSotaFromLogs()\">" +
                        GeneralVariables.getStringFromResource(R.string.html_export_sota) +
                        "</button>\n" +
                        "</div>" +
                        "</fieldset>" +
                        "</td></tr>  </table>" +
                        "<table bgcolor=#a1a1a1 border=\"0\" cellpadding=\"0\" cellspacing=\"0\" width=\"100%%\">\n" +
                        "        <tr><td class=\"default\">"


                , String.format(GeneralVariables.getStringFromResource(R.string.html_message_page_count), q.pageCount)
                , GeneralVariables.getStringFromResource(R.string.html_message_page_size)
                , q.pageSize
                , GeneralVariables.getStringFromResource(R.string.html_message_query)

                , GeneralVariables.getStringFromResource(R.string.html_callsign)
                , q.callsign
                , GeneralVariables.getStringFromResource(R.string.html_start_date_swl_message)
                , q.startDate
                , GeneralVariables.getStringFromResource(R.string.html_end_date_swl_message)
                , q.endDate

                , qIsQSL.equals("") ? "checked=\"true\"" : ""
                , qIsQSL.equals("0") ? "checked=\"true\"" : ""
                , qIsQSL.equals("1") ? "checked=\"true\"" : ""


                , qIsImported.equals("") ? "checked=\"true\"" : ""
                , qIsImported.equals("0") ? "checked=\"true\"" : ""
                , qIsImported.equals("1") ? "checked=\"true\"" : ""
        ));


        pager(result, "QSOLogs", q, "&QSL=" + qIsQSL + "&Imported=" + qIsImported);
        result.append("\n");
        result.append("</td>");
        HtmlContext.tableRowEnd(result);
        HtmlContext.tableEnd(result);
        result.append("</form>");
        //" </td></tr> </table></form>\n"


        HtmlContext.tableBegin(result, false, true).append("\n");

        //Header
        HtmlContext.tableRowBegin(result).append("\n");
        HtmlContext.tableCellHeader(result, "No.", "QSL"
                        , GeneralVariables.getStringFromResource(R.string.html_qso_source)
                        , GeneralVariables.getStringFromResource(R.string.html_callsign)
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_grid)
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_mode)
                        , GeneralVariables.getStringFromResource(R.string.html_rst_sent)
                        , GeneralVariables.getStringFromResource(R.string.html_rst_rcvd)
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_start_day)//"qso date"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_start_time)//"time_on"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_end_date)//qso date off
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_end_time)//"time_off"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_band)
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_freq)
                        , GeneralVariables.getStringFromResource(R.string.html_callsign)//"station_callsign"
                        , GeneralVariables.getStringFromResource(R.string.html_qsl_grid)//"my_gridsquare"
                        , GeneralVariables.getStringFromResource(R.string.html_comment))//"comment")
                .append("\n");
        HtmlContext.tableRowEnd(result).append("\n");

        //Table body
        int order = 0;
        while (cursor.moveToNext()) {
            HtmlContext.tableRowBegin(result, true, order % 2 != 0).append("\n");

            String call = cursor.getString(cursor.getColumnIndex("call"));
            boolean isQSL = cursor.getInt(cursor.getColumnIndex("isQSL")) == 1;
            boolean isLotW_Import = cursor.getInt(cursor.getColumnIndex("isLotW_import")) == 1;
            boolean isLotW_QSL = cursor.getInt(cursor.getColumnIndex("isLotW_QSL")) == 1;
            String gridsquare = cursor.getString(cursor.getColumnIndex("gridsquare"));
            String mode = cursor.getString(cursor.getColumnIndex("mode"));
            String rst_sent = cursor.getString(cursor.getColumnIndex("rst_sent"));
            String rst_rcvd = cursor.getString(cursor.getColumnIndex("rst_rcvd"));
            String qso_date = cursor.getString(cursor.getColumnIndex("qso_date"));
            String time_on = cursor.getString(cursor.getColumnIndex("time_on"));
            String qso_date_off = cursor.getString(cursor.getColumnIndex("qso_date_off"));
            String time_off = cursor.getString(cursor.getColumnIndex("time_off"));
            String band = cursor.getString(cursor.getColumnIndex("band"));
            String freq = cursor.getString(cursor.getColumnIndex("freq"));
            String station_callsign = cursor.getString(cursor.getColumnIndex("station_callsign"));
            String my_gridsquare = cursor.getString(cursor.getColumnIndex("my_gridsquare"));
            String comment = cursor.getString(cursor.getColumnIndex("comment"));


            HtmlContext.tableCell(result, String.format("%d", order + 1 + q.pageSize * (q.page - 1)));
            HtmlContext.tableCell(result, (isQSL || isLotW_QSL) ? "<font color=green>√</font>" : "<font color=red>✗</font>");
            HtmlContext.tableCell(result, isLotW_Import ?
                    String.format("<font color=red>%s</font>"
                            , GeneralVariables.getStringFromResource(R.string.html_qso_external))
                    : String.format("<font color=green>%s</font>"
                    , GeneralVariables.getStringFromResource(R.string.html_qso_raw)));//whether imported
            HtmlContext.tableCell(result, callsignLink("QSOLogs", q.pageSize, call));
            HtmlContext.tableCell(result, gridsquare == null ? "" : gridsquare, mode, rst_sent, rst_rcvd
                    , qso_date, time_on, qso_date_off, time_off, band, freq);
            HtmlContext.tableCell(result, callsignLink("QSOLogs", q.pageSize, station_callsign));
            HtmlContext.tableCell(result, my_gridsquare == null ? "" : my_gridsquare
                    , comment).append("\n");

            HtmlContext.tableRowEnd(result).append("\n");

            order++;
        }
        cursor.close();
        HtmlContext.tableEnd(result).append("<br>\n");

        return Response.newFixedLengthResponse(HtmlContext.HTML_STRING(result.toString()));
    }

    /**
     * Get all QSO logs
     *
     * @return HTML
     */
    private String showAllQSL() {
        Cursor cursor = mainViewModel.databaseOpr.getDb().rawQuery(
                "select * from QSLTable order by ID DESC ", null);
        return HtmlContext.ListTableContext(cursor, true);
    }

    /**
     * Get logs by month
     *
     * @param month month, yyyymm
     * @return HTML
     */
    private String showQSLByMonth(String month) {
        Cursor cursor = mainViewModel.databaseOpr.getDb().rawQuery(
                "select * from QSLTable  WHERE SUBSTR(qso_date,1,?)=? \n" +
                        "order by ID DESC ", new String[]{String.valueOf(month.length()), month});
        return HtmlContext.ListTableContext(cursor, true);
    }

    /**
     * Query the latest decoded messages
     *
     * @return html
     */
    private String getNewMessages() {
        StringBuilder result = new StringBuilder();
        result.append("<script language=\"JavaScript\">\n" +
                "function myrefresh(){\n" +
                "window.location.reload();\n" +
                "}\n" +
                "setTimeout('myrefresh()',5000); // reload every 5 s (value in ms)\n" +
                "</script>");
        HtmlContext.tableBegin(result, false, true).append("\n");

        HtmlContext.tableRowBegin(result);
        HtmlContext.tableCellHeader(result, "UTC", "dB", "Δt"
                , GeneralVariables.getStringFromResource(R.string.html_qsl_freq)
                , GeneralVariables.getStringFromResource(R.string.message)
                , GeneralVariables.getStringFromResource(R.string.html_carrier_frequency_band));
        HtmlContext.tableRowEnd(result).append("\n");

        int order = 0;
        if (mainViewModel.currentMessages != null) {
            for (Ft8Message message : mainViewModel.currentMessages) {
                HtmlContext.tableRowBegin(result, true, order % 2 != 0)
                        .append("\n").append(message.toHtml());
                HtmlContext.tableRowEnd(result).append("\n");
                order++;
            }
        }
        HtmlContext.tableEnd(result).append("<br>\n");
        return result.toString();
    }

    /**
     * HTML for importing FT8CN log files
     *
     * @return HTML
     */
    private String showImportLog() {
        StringBuilder result = new StringBuilder();
        HtmlContext.tableBegin(result, false, 0, true).append("\n");
        HtmlContext.tableRowBegin(result, false, true);
        HtmlContext.tableCell(result, String.format("%s<font size=5 color=red>%s</font>%s"
                , GeneralVariables.getStringFromResource(R.string.html_please_select)
                , GeneralVariables.getStringFromResource(R.string.html_adi_format)
                , GeneralVariables.getStringFromResource(R.string.html_file_in_other_format)));

        HtmlContext.tableRowEnd(result).append("\n");
        HtmlContext.tableRowBegin(result).append("\n");

        result.append("<td class=\"default\"><br><form action=\"importLogData\" method=\"post\"\n" +
                "            enctype=\"multipart/form-data\"\n" +
                "            onsubmit=\"var b=this.querySelector('input[type=submit]');" +
                "b.disabled=true;var d=0;setInterval(function(){d=(d%3)+1;" +
                "b.value='Uploading'+'...'.substring(0,d)},500)\">\n" +
                "            <input type=\"file\" name=\"file1\" id=\"file1\" title=\"select ADI file\" accept=\".adi,.txt\" />\n" +
                "            <input type=\"submit\" value=\"" + GeneralVariables.getStringFromResource(R.string.html_file_upload) + "\" />\n" +
                "        </form></td>");
        HtmlContext.tableRowEnd(result).append("\n");
        HtmlContext.tableEnd(result).append("\n");
        return result.toString();
    }

    @SuppressLint("Range")
    private String showQSLTable() {

        StringBuilder result = new StringBuilder();
        // SOTA export: prompt, then go to the download URL
        result.append("<script>\n" +
                "function exportSota(period) {\n" +
                "  var s = prompt('SOTA Summit (e.g. BV/NT-032):', '');\n" +
                "  if (s !== null && s.trim() !== '') {\n" +
                "    window.location.href = '/downSotaCsv/' + period + '?summit=' + encodeURIComponent(s.trim());\n" +
                "  }\n" +
                "}\n" +
                "</script>\n");
        HtmlContext.tableBegin(result, false, 1, true).append("\n");
        HtmlContext.tableRowBegin(result).append("\n");

        HtmlContext.tableCellHeader(result
                , GeneralVariables.getStringFromResource(R.string.html_time)
                , GeneralVariables.getStringFromResource(R.string.html_total)
                , GeneralVariables.getStringFromResource(R.string.html_operation)
                , GeneralVariables.getStringFromResource(R.string.html_operation)
                , GeneralVariables.getStringFromResource(R.string.html_operation)
                , GeneralVariables.getStringFromResource(R.string.html_operation)
        ).append("\n");

        HtmlContext.tableRowEnd(result).append("\n");

        Cursor cursor = mainViewModel.databaseOpr.getDb().rawQuery("select count(*) as b from QSLTable"
                , null);
        cursor.moveToFirst();

        result.append(String.format("<tr><td align=center class=\"default\"><a href=\"/showAllQsl\">%s</a></td>"
                , GeneralVariables.getStringFromResource(R.string.html_all_logs)));
        result.append(String.format("<td align=center class=\"default\">%s</td>", cursor.getString(cursor.getColumnIndex("b"))));
        result.append(String.format("<td align=center class=\"default\"><a href=\"/downAllQsl\">%s</a></td>"
                , GeneralVariables.getStringFromResource(R.string.html_download)));
        result.append(String.format("<td align=center class=\"default\"><a href=\"#\" onclick=\"exportSota('ALL');return false;\">%s</a></td>"
                , GeneralVariables.getStringFromResource(R.string.html_export_sota)));
        result.append("<td align=center class=\"default\"></td><td></td></tr>");
        cursor.close();

        cursor = mainViewModel.databaseOpr.getDb().rawQuery("select count(*) as b from QSLTable\n" +
                "WHERE SUBSTR(qso_date,1,8)=?", new String[]{UtcTimer.getYYYYMMDD(UtcTimer.getSystemTime())});
        cursor.moveToFirst();

        HtmlContext.tableRowBegin(result, true, true).append("\n");
        HtmlContext.tableCell(result, String.format("<a href=\"/showQsl/%s\">%s</a>"
                , UtcTimer.getYYYYMMDD(UtcTimer.getSystemTime())
                , GeneralVariables.getStringFromResource(R.string.html_today_log)));
        HtmlContext.tableCell(result, cursor.getString(cursor.getColumnIndex("b")));
        HtmlContext.tableCell(result, String.format("<a href=\"/downQsl/%s\">%s</a>"
                , UtcTimer.getYYYYMMDD(UtcTimer.getSystemTime())
                , GeneralVariables.getStringFromResource(R.string.html_download_all)));
        HtmlContext.tableCell(result, String.format("<a href=\"#\" onclick=\"exportSota('%s');return false;\">%s</a>"
                , UtcTimer.getYYYYMMDD(UtcTimer.getSystemTime())
                , GeneralVariables.getStringFromResource(R.string.html_export_sota)));
        HtmlContext.tableCell(result, String.format("<a href=\"/downQslNoQSL/%s\">%s</a>"
                , UtcTimer.getYYYYMMDD(UtcTimer.getSystemTime())
                , GeneralVariables.getStringFromResource(R.string.html_download_unconfirmed)));
        HtmlContext.tableCell(result, String.format("<a href=\"/delQsl/%s\">%s</a>"
                , UtcTimer.getYYYYMMDD(UtcTimer.getSystemTime())
                , GeneralVariables.getStringFromResource(R.string.html_delete))).append("\n");

        HtmlContext.tableRowEnd(result).append("\n");

        cursor.close();

        int order = 1;
        cursor = html(mainViewModel.databaseOpr.getDb()
                .rawQuery("select SUBSTR(qso_date,1,6) as a,count(*) as b from QSLTable\n" +
                        "group by SUBSTR(qso_date,1,6)", null));
        while (cursor.moveToNext()) {
            HtmlContext.tableRowBegin(result, true, order % 2 == 0);

            HtmlContext.tableCell(result, String.format("<a href=\"/showQsl/%s\">%s</a>"
                    , cursor.getString(cursor.getColumnIndex("a"))
                    , cursor.getString(cursor.getColumnIndex("a"))));

            HtmlContext.tableCell(result, cursor.getString(cursor.getColumnIndex("b")));
            HtmlContext.tableCell(result, String.format("<a href=\"/downQsl/%s\">%s</a>"
                    , cursor.getString(cursor.getColumnIndex("a"))
                    , GeneralVariables.getStringFromResource(R.string.html_download_all)));
            HtmlContext.tableCell(result, String.format("<a href=\"#\" onclick=\"exportSota('%s');return false;\">%s</a>"
                    , cursor.getString(cursor.getColumnIndex("a"))
                    , GeneralVariables.getStringFromResource(R.string.html_export_sota)));
            HtmlContext.tableCell(result, String.format("<a href=\"/downQslNoQSL/%s\">%s</a>"
                    , cursor.getString(cursor.getColumnIndex("a"))
                    , GeneralVariables.getStringFromResource(R.string.html_download_unconfirmed)));
            HtmlContext.tableCell(result, String.format("<a href=\"/delQsl/%s\">%s</a>"
                    , cursor.getString(cursor.getColumnIndex("a"))
                    , GeneralVariables.getStringFromResource(R.string.html_delete))).append("\n");

            HtmlContext.tableRowEnd(result).append("\n");
            order++;
        }
        HtmlContext.tableEnd(result).append("\n");
        cursor.close();
        return result.toString();
    }

    private String downQSLByMonth(String month, boolean downall) {
        Cursor cursor;
        if (downall) {
            cursor = mainViewModel.databaseOpr.getDb().rawQuery("select * from QSLTable \n" +
                            "WHERE (SUBSTR(qso_date,1,?)=?)"
                    , new String[]{String.valueOf(month.length()), month});
        } else {
            cursor = mainViewModel.databaseOpr.getDb().rawQuery("select * from QSLTable \n" +
                            "WHERE (SUBSTR(qso_date,1,?)=?)and(isLotW_QSL=0 and isQSL=0)"
                    , new String[]{String.valueOf(month.length()), month});

        }
		return mainViewModel.databaseOpr.downQSLTable(cursor, false);
    }

    /**
     * Download all logs
     *
     * @return String
     */
    private String downAllQSl() {
        Cursor cursor = mainViewModel.databaseOpr.getDb().rawQuery("select * from QSLTable", null);
		return mainViewModel.databaseOpr.downQSLTable(cursor, false);
    }

    /**
     * Convert a band name to the frequency string SOTA CSV needs
     * e.g. "20m" -> "14MHz"
     */
    private String bandToSotaFreq(String band) {
        if (band == null) return "";
        switch (band.toLowerCase(Locale.ROOT)) {
            case "160m": return "1.8MHz";
            case "80m":  return "3.5MHz";
            case "60m":  return "5MHz";
            case "40m":  return "7MHz";
            case "30m":  return "10MHz";
            case "20m":  return "14MHz";
            case "17m":  return "18MHz";
            case "15m":  return "21MHz";
            case "12m":  return "24MHz";
            case "10m":  return "28MHz";
            case "6m":   return "50MHz";
            case "4m":   return "70MHz";
            case "2m":   return "144MHz";
            case "70cm": return "432MHz";
            case "23cm": return "1240MHz";
            default:     return band;
        }
    }

    /**
     * Export SOTA V2 CSV by month or in full from the export log list page
     * If month is null export everything, else filter by YYYYMM or YYYYMMDD
     */
    @SuppressLint("Range")
    private Response exportSotaCsvByMonth(String summit, String month) {
        String safeSummit = summit.replace("/", "-")
                .replace("\\", "-")
                .replace(":", "-")
                .replace("?", "-")
                .replace("*", "-");
        String fileName = String.format("sota_%s%s.csv",
                safeSummit.isEmpty() ? "log" : safeSummit,
                month != null ? "_" + month : "");

        Cursor cursor;
        if (month == null) {
            cursor = mainViewModel.databaseOpr.getDb().rawQuery(
                    "select * from QSLTable order by qso_date asc, time_on asc", null);
        } else {
            cursor = mainViewModel.databaseOpr.getDb().rawQuery(
                    "select * from QSLTable WHERE SUBSTR(qso_date,1,?)=? order by qso_date asc, time_on asc",
                    new String[]{String.valueOf(month.length()), month});
        }
        cursor.moveToPosition(-1);

        StringBuilder sb = new StringBuilder();
        while (cursor.moveToNext()) {
            String call            = cursor.getString(cursor.getColumnIndex("call"));
            String stationCallsign = cursor.getString(cursor.getColumnIndex("station_callsign"));
            String qsoDate         = cursor.getString(cursor.getColumnIndex("qso_date"));
            String timeOn          = cursor.getString(cursor.getColumnIndex("time_on"));
            String band            = cursor.getString(cursor.getColumnIndex("band"));
            String mode            = cursor.getString(cursor.getColumnIndex("mode"));

            String sotaDate = "";
            if (qsoDate != null && qsoDate.length() >= 8) {
                sotaDate = qsoDate.substring(6, 8) + "/" + qsoDate.substring(4, 6) + "/" + qsoDate.substring(0, 4);
            }
            String sotaTime = "";
            if (timeOn != null && timeOn.length() >= 4) {
                sotaTime = timeOn.substring(0, 2) + ":" + timeOn.substring(2, 4);
            }
            String myCall = (stationCallsign != null && !stationCallsign.isEmpty())
                    ? stationCallsign : GeneralVariables.myCallsign;

            sb.append(String.format("V2,%s,%s,%s,%s,%s,DATA,%s,,%s\n",
                    myCall, summit, sotaDate, sotaTime, bandToSotaFreq(band), call, mode));
        }
        cursor.close();

        return attachment(fileName, sb.toString());
    }

    /**
     * Export in SOTA V2 CSV format
     * Format: V2,MyCall,Summit,DD/MM/YYYY,HH:MM,Freq,ModeCat,TheirCall,TheirSummit,Mode
     */
    @SuppressLint("Range")
    private Response exportSotaCsv(String summit, String callsign, String start_date, String end_date, String extWhere) {
        String safeSummit = summit.replace("/", "-")
                .replace("\\", "-")
                .replace(":", "-")
                .replace("?", "-")
                .replace("*", "-");
        String fileName = String.format("sota_%s.csv", safeSummit.isEmpty() ? "log" : safeSummit);

        String whereStr = String.format("%%%s%%", callsign);
        Cursor cursor = mainViewModel.databaseOpr.getDb().rawQuery(
                "select * from QSLTable where (([call] LIKE ?)OR(station_callsign LIKE ?)) "
                        + extWhere
                        + " order by qso_date asc, time_on asc",
                new String[]{whereStr, whereStr});
        cursor.moveToPosition(-1);

        StringBuilder result = new StringBuilder();
        while (cursor.moveToNext()) {
            String call             = cursor.getString(cursor.getColumnIndex("call"));
            String stationCallsign  = cursor.getString(cursor.getColumnIndex("station_callsign"));
            String qsoDate          = cursor.getString(cursor.getColumnIndex("qso_date"));  // YYYYMMDD
            String timeOn           = cursor.getString(cursor.getColumnIndex("time_on"));   // HHMMSS
            String band             = cursor.getString(cursor.getColumnIndex("band"));
            String mode             = cursor.getString(cursor.getColumnIndex("mode"));

            // Date conversion: YYYYMMDD -> DD/MM/YYYY
            String sotaDate = "";
            if (qsoDate != null && qsoDate.length() >= 8) {
                sotaDate = qsoDate.substring(6, 8) + "/" + qsoDate.substring(4, 6) + "/" + qsoDate.substring(0, 4);
            }
            // Time conversion: HHMMSS -> HH:MM
            String sotaTime = "";
            if (timeOn != null && timeOn.length() >= 4) {
                sotaTime = timeOn.substring(0, 2) + ":" + timeOn.substring(2, 4);
            }

            String sotaFreq = bandToSotaFreq(band);
            String myCall = (stationCallsign != null && !stationCallsign.isEmpty())
                    ? stationCallsign : GeneralVariables.myCallsign;

            // V2,MyCall,Summit,Date,Time,Freq,ModeCat,TheirCall,TheirSummit(blank unless S2S),Mode
            result.append(String.format("V2,%s,%s,%s,%s,%s,DATA,%s,,%s\n",
                    myCall, summit, sotaDate, sotaTime, sotaFreq, call, mode));
        }
        cursor.close();

        return attachment(fileName, result.toString());
    }


}
