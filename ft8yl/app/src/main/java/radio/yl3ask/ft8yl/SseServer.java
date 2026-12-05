package radio.yl3ask.ft8yl;

import android.util.Log;
import androidx.core.app.NotificationCompat;
import com.google.common.net.HttpHeaders;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Deque;
import java.util.LinkedList;
import java.util.concurrent.Executors;
import org.json.JSONObject;
import org.nanohttpd.protocols.http.IHTTPSession;
import org.nanohttpd.protocols.http.NanoHTTPD;
import org.nanohttpd.protocols.http.response.Response;
import org.nanohttpd.protocols.http.response.Status;

/* JADX INFO: loaded from: classes12.dex */
public class SseServer extends NanoHTTPD {
    public static final int DEFAULT_PORT = 7051;
    private static final int MAX_SIZE = 900;
    private static final String TAG = "SseServer";
    private static boolean sseRunning = false;
    private static final Deque<MonitorMessageRecord> monitorMessageQueue = new LinkedList();

    public static class MonitorMessageRecord {
        private String debugMode;
        private String fieldName;
        private String fieldValue;
        private String message;
        private String tag;
        private long timestamp;

        public MonitorMessageRecord(long timestamp, int opt, String para1, String para2, String para3) {
            if (opt == 0) {
                this.timestamp = timestamp;
                this.tag = para1;
                this.debugMode = para2;
                this.message = para3;
                return;
            }
            if (opt == 1) {
                this.fieldName = para2;
                this.fieldValue = para3;
            }
        }

        public long getTimestamp() {
            return this.timestamp;
        }

        public String getMessage() {
            return this.message;
        }

        public String getTag() {
            return this.tag;
        }

        public String getDebugMode() {
            return this.debugMode;
        }

        public String getfieldName() {
            return this.fieldName;
        }

        public String getfieldValue() {
            return this.fieldValue;
        }

        public String toString() {
            return "MessageRecord{timestamp=" + this.timestamp + ", message='" + this.message + "'}";
        }
    }

    public static synchronized void addMonitorMessage(String tag, String debugMode, String message) {
        long currentTimestamp = System.currentTimeMillis();
        MonitorMessageRecord record = new MonitorMessageRecord(currentTimestamp, 0, tag, debugMode, message);
        monitorMessageQueue.add(record);
        if (monitorMessageQueue.size() > 900 && !monitorMessageQueue.isEmpty()) {
            monitorMessageQueue.pollFirst();
        }
    }

    public static synchronized void addMonitorMessage_field(String fieldName, String fieldValue) {
        long currentTimestamp = System.currentTimeMillis();
        MonitorMessageRecord record = new MonitorMessageRecord(currentTimestamp, 1, "I", fieldName, fieldValue);
        monitorMessageQueue.add(record);
        if (monitorMessageQueue.size() > 900) {
            monitorMessageQueue.pollFirst();
        }
    }

    public static MonitorMessageRecord getEarliestMessage() {
        if (monitorMessageQueue.isEmpty()) {
            return null;
        }
        return monitorMessageQueue.pollFirst();
    }

    public SseServer(int port) {
        super(port);
        sseRunning = true;
        Log.e(TAG, "SSE SseServer Start..");
        Log.e(TAG, "SSE SseServer Start..in port " + port);
        String version = NanoHTTPD.class.getPackage().getImplementationVersion();
        Log.e(TAG, "SSE NanoHTTPD loaded from: " + version + "");
        try {
            start(DEFAULT_PORT, true);
            addMonitorMessage(TAG, "I", "SSE Start...");
        } catch (IOException e) {
            Log.e(TAG, "SSE SseServer Fail!!!" + e.getMessage());
        }
    }

    public SseServer() throws IOException {
        this(DEFAULT_PORT);
    }

    @Override // org.nanohttpd.protocols.http.NanoHTTPD
    public Response serve(IHTTPSession session) {
        if ("OPTIONS".equalsIgnoreCase(session.getMethod().name())) {
            Response o = Response.newFixedLengthResponse(Status.OK, NanoHTTPD.MIME_PLAINTEXT, "");
            o.addHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "*");
            o.addHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, "GET, OPTIONS");
            o.addHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, HttpHeaders.CONTENT_TYPE);
            return o;
        }
        if ("/events".equals(session.getUri())) {
            try {
                PipedInputStream in = new PipedInputStream();
                final PipedOutputStream out = new PipedOutputStream(in);
                Executors.newSingleThreadExecutor().submit(new Runnable() { // from class: radio.yl3ask.ft8yl.SseServer$$ExternalSyntheticLambda0
                    @Override // java.lang.Runnable
                    public final void run() {
                        SseServer.lambda$serve$0(out);
                    }
                });
                Response resp = Response.newChunkedResponse(Status.OK, "text/event-stream; charset=utf-8", in);
                resp.setUseGzip(false);
                resp.addHeader("Cache-Control", "no-cache");
                resp.addHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "*");
                return resp;
            } catch (Exception e) {
                return Response.newFixedLengthResponse(Status.INTERNAL_ERROR, NanoHTTPD.MIME_PLAINTEXT, "SSE 伺服器啟動失敗: " + e.getMessage());
            }
        }
        return Response.newFixedLengthResponse("SSE Server Running.");
    }

    static /* synthetic */ void lambda$serve$0(PipedOutputStream out) {
        try {
            PrintWriter pw = new PrintWriter((Writer) new OutputStreamWriter(out, StandardCharsets.UTF_8), true);
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    MonitorMessageRecord record = getEarliestMessage();
                    if (record != null) {
                        long timestamp = record.getTimestamp();
                        String tag = record.getTag();
                        String debugMode = record.getDebugMode();
                        String message = record.getMessage();
                        String fieldName = record.getfieldName();
                        String fieldValue = record.getfieldValue();
                        JSONObject msgObj = new JSONObject();
                        msgObj.put("time", timestamp);
                        msgObj.put("tag", tag);
                        msgObj.put("debugmode", debugMode);
                        msgObj.put(NotificationCompat.CATEGORY_MESSAGE, message);
                        msgObj.put("fieldname", fieldName);
                        msgObj.put("fieldvalue", fieldValue);
                        String json = msgObj.toString();
                        pw.println("data: " + json);
                        pw.println("");
                        pw.flush();
                    }
                    Thread.sleep(100L);
                } catch (Throwable th) {
                    try {
                        pw.close();
                    } catch (Throwable th2) {
                        th.addSuppressed(th2);
                    }
                    throw th;
                }
            }
            pw.close();
        } catch (Exception e) {
        }
    }

    public static String SSEClient() {
        String SSEIp = GeneralVariables.getLocalIpAddress();
        return "<style>\n#scrollPaused {\n  position: fixed;\n  top: 40px;\n  right: 30px;\n  background-color: #ffc;\n  color: #000;\n  padding: 5px 10px;\n  border: 1px solid #ccc;\n  border-radius: 5px;\n  font-family: monospace;\n  display: none;\n  z-index: 9999;\n  animation: blink 1.4s infinite;\n}\n@keyframes blink {\n  0% { opacity: 0; }\n  50% { opacity: 1; }\n  100% { opacity: 0; }\n}\n#floatingListPanel1 {\n  position: fixed;\n  top: 80px;\n  right: 60;\n  width: 220px;\n  max-height: 60vh;\n  background-color: #f0f0f0;\n  border-left: 2px solid #999;\n  box-shadow: -2px 2px 5px rgba(0,0,0,0.2);\n  z-index: 9998;\n  padding: 10px;\n  overflow-y: auto;\n  font-family: monospace;\n  font-size: 10pt;\n  border-radius: 10px 0 0 10px;\n}\nfloating-header1 {\n  font-weight: bold;\n  margin-bottom: 10px;\n  background: #6200EE;\n  color: white;\n  padding: 5px 10px;\n  border-radius: 6px;\n}\n#floatingListCallMe {\n  list-style-type: square;\n  padding-left: 20px;\n  max-height: calc(1.2em * 5);\n  min-height: calc(1.2em * 5);\n  overflow-y: auto;\n  margin: 0;\n}\n#floatingListPanel2 {\n  position: fixed;\n  top: 220px;\n  right: 60;\n  width: 220px;\n  max-height: 60vh;\n  background-color: #f0f0f0;\n  border-left: 2px solid #999;\n  box-shadow: -2px 2px 5px rgba(0,0,0,0.2);\n  z-index: 9998;\n  padding: 10px;\n  overflow-y: auto;\n  font-family: monospace;\n  font-size: 10pt;\n  border-radius: 10px 0 0 10px;\n}\nfloating-header2 {\n  font-weight: bold;\n  margin-bottom: 10px;\n  background: #6200EE;\n  color: white;\n  padding: 5px 10px;\n  border-radius: 6px;\n}\n#floatingListignore {\n  list-style-type: square;\n  padding-left: 20px;\n  max-height: calc(1.2em * 5);\n  min-height: calc(1.2em * 5);\n  overflow-y: auto;\n  margin: 0;\n}\n</style>\n<div id=\"scrollPaused\" style=\"position:fixed; top:40px; right:30px; background-color:#ffc; color:#000; padding:5px 10px; border:1px solid #ccc; border-radius:5px; font-family:monospace; display:none; z-index:9999;\">畫面捲動暫停</div>\n<div id=\"newMessages\" style=\"font-family:monospace; overflow:auto; height:60vh;\"></div>\nFreq:<span id=\"freq\" style=\"font-family:monospace;height:4vh;\">Loading</span>\nSwr:<span id=\"swr\" style=\"font-family:monospace;height:4vh;\">Loading</span>\nPower:<span id=\"power\" style=\"font-family:monospace;height:4vh;\">Loading</span>\nCQ:<span id=\"cq\" style=\"font-family:monospace;height:4vh;\">Loading</span>\nCnt:<span id=\"cqcnt\" style=\"font-family:monospace;height:4vh;\">Loading</span>\nMaxRetry:<span id=\"maxretry\" style=\"font-family:monospace;height:4vh;\">Loading</span>\n<DIV style='display:flex; align-items:center; gap:10px; margin:5px;'>\n<button onclick='clearMessages()' style='margin:5px;'>🧹 " + GeneralVariables.getStringFromResource(R.string.SSE_clearLog) + "</button>\n  <label for='tagList' style='font-size: 10pt;'><b>" + GeneralVariables.getStringFromResource(R.string.SSE_tagList) + "</b></label>\n   <select id='tagList' size='5' style='min-width:150px;' ondblclick='addSelectedTagToFilter()'></select>\n <label for=\"tagFilter\"><b>" + GeneralVariables.getStringFromResource(R.string.SSE_tagFilter) + "</b></label>\n   <input type='text' id='tagFilter' placeholder='TagFilter' maxlength='100' style='width:200px;'>\n <DIV style='display: flex; flex-direction: column; margin: 5px;'><label>" + GeneralVariables.getStringFromResource(R.string.SSE_debugLevel) + "<input type='checkbox' id='t_debug' checked> Debug <input type='checkbox' id='t_info' checked> Info <input type='checkbox' id='t_error' checked> Error</label></div></div>\n<div id='floatingListPanel1'>\n  <div class='floating-header1'>📋 Call Me</div>\n  <ul id='floatingListCallMe'>\n  </ul>\n</div>\n<div id='floatingListPanel2'>\n  <div class='floating-header2'>📋 Ignore</div>\n  <ul id='floatingListignore'>\n  </ul>\n</div>\n<script>sseUrl = 'http://" + SSEIp + ":7051/events';\n function formatTimestamp(timestamp) {\n const date = new Date(timestamp);\n const hours = String(date.getHours()).padStart(2, '0');\n const minutes = String(date.getMinutes()).padStart(2, '0');\n const seconds = String(date.getSeconds()).padStart(2, '0');\n return `${hours}:${minutes}:${seconds}`;\n}\nfunction clearMessages() {\n  const container = document.getElementById('newMessages');\n  container.innerHTML = '';\n}\nconst container = document.getElementById('newMessages');\nconst tagList = document.getElementById('tagList');\nconst tagFilterInput = document.getElementById('tagFilter');\nlet knownTags = [];\nfunction addTag(tag) {\n  tag = String(tag || '').trim();\n  if (!tag || knownTags.includes(tag)) return;\n  knownTags.push(tag);\n  knownTags.sort((a, b) => a.localeCompare(b));\n  renderTagList();\n }\nfunction renderTagList() {\n      tagList.innerHTML = '';\n      knownTags.forEach(tag => {\n      const opt = document.createElement('option');\n      opt.textContent = tag;\n      tagList.appendChild(opt);\n      });\n  }\nfunction addSelectedTagToFilter() {\n      const selected = tagList.value;\n      if (!selected) return;\n         let current = tagFilterInput.value.split(',').map(t => t.trim()).filter(t => t.length > 0);\n         if (!current.includes(selected)) {\n            current.push(selected)\n            tagFilterInput.value = current.join(', ');\n            }\n   }\nfunction addFloatingItemCallMe(text) {\n  const ul = document.getElementById('floatingListCallMe');\n  const li = document.createElement('li');\n  li.textContent = text;\n  ul.appendChild(li);\n}\nfunction clearFloatingItemCallMe() {\n  const ul = document.getElementById('floatingListCallMe');\n  ul.innerHTML = '';\n}\nfunction addFloatingItemignore(text) {\n  const ul = document.getElementById('floatingListignore');\n  const li = document.createElement('li');\n  li.textContent = text;\n  ul.appendChild(li);\n}\nfunction clearFloatingItemignore() {\n  const ul = document.getElementById('floatingListignore');\n  ul.innerHTML = '';\n}\nconst es = new EventSource(sseUrl);\n  es.onmessage = evt => {\n  console.log('▶️ got SSE:', evt.data);\n    try {\nconst item = JSON.parse(evt.data);\nif (item.fieldname) {\n    if(item.fieldname==\"callmelist\")\n    {\n        if(item.fieldvalue!=\"\")\n       \t{\n\t    \t addFloatingItemCallMe(item.fieldvalue);\n      \t\t}\n        else\n       \t{\n\t    \t clearFloatingItemCallMe();\n      \t\t}\n    }\n    else if(item.fieldname==\"ignorelist\")\n    {\n        if(item.fieldvalue!=\"\")\n       \t{\n\t    \t addFloatingItemignore(item.fieldvalue);\n      \t\t}\n        else\n       \t{\n\t    \t clearFloatingItemignore();\n      \t\t}\n    }\n    else if(item.fieldvalue)\n      {\n        document.getElementById(item.fieldname).innerHTML = `[${item.fieldvalue}] `; \n      }\n   }\nif (item.time && item.msg) {\nconst formattedTime = formatTimestamp(item.time);\nconst cleanTag = (item.tag || '').replace(/[\\r\\n]+/g, ' ');\nconst cleanMsg = (item.msg || '').replace(/[\\r\\n]+/g, ' ');\nif (item.tag) {\n   addTag(item.tag);\n }\nconst activeFilterTags = tagFilterInput.value.split(',').map(t => t.trim()).filter(t => t.length > 0);\nlet shouldDisplay =activeFilterTags.length === 0 || (item.tag && activeFilterTags.includes(cleanTag));\nif (item.debugmode)\n{  const debugLevel = item.debugmode.toUpperCase();\n   if (debugLevel === 'I' && !document.getElementById('t_info').checked){\n        shouldDisplay=false;\n   }\n   if (debugLevel === 'D' && !document.getElementById('t_debug').checked){\n        shouldDisplay=false;\n   }\n   if (debugLevel === 'E' && !document.getElementById('t_error').checked){\n        shouldDisplay=false;\n   }\n}\nif (shouldDisplay) {\ndocument.getElementById('newMessages')\n    .insertAdjacentHTML('beforeend', \n        `<pre>[${formattedTime}] <span style='display:inline-block; width:130px;'>[${cleanTag}]</span> ${cleanMsg}</pre>`);\n  }\n}\n} catch (error) {\n  document.getElementById('newMessages')\n.insertAdjacentHTML('beforeend', `<pre>Error: ${error.message} ${evt.data}</pre>`);\n}\nconst maxLines = 1000;\n while (container.children.length > maxLines) { \n   container.removeChild(container.firstChild);\n  }\n const tolerance = 100;const isAtBottom = container.scrollHeight - container.scrollTop - container.clientHeight <= tolerance;\n requestAnimationFrame(() => {\n if (isAtBottom) {\n  container.scrollTop = container.scrollHeight;\n    scrollPaused.style.display = 'none';\n  } else {\n    scrollPaused.style.display = 'block';\n  }\n });\n};\n</script>\n";
    }
}
