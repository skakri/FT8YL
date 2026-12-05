#!/usr/bin/env python3
"""Exercise FT8TransmitSignal's actual selection and completion methods on the JVM."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = ROOT / "ft8yl/app/src/main/java/radio/yl3ask/ft8yl/ft8transmit"
SOURCE = (PACKAGE / "FT8TransmitSignal.java").read_text()


def method(signature):
    start = SOURCE.index(signature)
    opening = SOURCE.index("{", start)
    i, depth, state = opening, 0, "code"
    while i < len(SOURCE):
        c, nxt = SOURCE[i], SOURCE[i + 1 : i + 2]
        if state == "code":
            if c == '"':
                state = "string"
            elif c == "'":
                state = "char"
            elif c == "/" and nxt == "/":
                state = "line"
                i += 1
            elif c == "/" and nxt == "*":
                state = "block"
                i += 1
            elif c == "{":
                depth += 1
            elif c == "}":
                depth -= 1
                if depth == 0:
                    return SOURCE[start : i + 1]
        elif state in ("string", "char"):
            if c == "\\":
                i += 1
            elif (state == "string" and c == '"') or (state == "char" and c == "'"):
                state = "code"
        elif state == "line" and c == "\n":
            state = "code"
        elif state == "block" and c == "*" and nxt == "/":
            state = "code"
            i += 1
        i += 1
    raise ValueError(f"unterminated method {signature}")


harness = r'''
package radio.yl3ask.ft8yl.ft8transmit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CandidateCompletionIntegrationTest {
    static class Mutable<T> { void postValue(T value) { } }
    static class Logger { static void d(String t,String s) { } static void e(String t,String s) { } }
    static class Log extends Logger { }
    static class LogExt extends Logger { }
    static class Ft8Message { String extraInfo, callsignFrom, callsignTo; }
    static class Database { void writeConfig(String a,String b,Object c) { } }
    static class UtcTimer { static long getSystemTime() { return 100; } }
    static class BaseRigOperation { static String getFrequencyAllInfo(long hz) { return ""; } }
    static class ToastMessage { static void show(String s) { } }
    static class QSLRecord { QSLRecord(Object... args) { } }
    static class Success { void doAfterTransmit(QSLRecord r) { } }
    static class GeneralVariables {
        static final List<Map<String,Object>> candidateCallSignList_CQME = new ArrayList<>();
        static final List<Map<String,Object>> candidateCallSignList_CQ = new ArrayList<>();
        static final List<Ft8Message> transmitMessages = new ArrayList<>();
        static CandidateCompletionIntegrationTest ft8TransmitSignal;
        static String myCallsign = "YL3ASK"; static int qsoCnt; static boolean isFT4; static long band;
        static boolean checkFun1(String s) { return false; }
        static int checkFunOrderByExtraInfo(String s) { return 0; }
        static String getGridByCallsign(String s,Database d) { return ""; }
        static boolean checkFun2(String s) { return false; }
        static boolean checkFun3(String s) { return false; }
        static boolean checkIsMyCallsign(String s) { return false; }
        static String getMyMaidenhead4Grid() { return "KO26"; }
        static void addQSLCallsign(String s) { }
    }
    static final String TAG = "test";
    int functionOrder, sequential; boolean saveQso;
    long messageStartTime, messageEndTime;
    int receiveTargetReport=-100, sentTargetReport=-100, sendReport, receivedReport;
    float currentTxFrequency; String toMaidenheadGrid;
    TransmitCallsign toCallsign;
    Mutable<TransmitCallsign> mutableToCallsign = new Mutable<>();
    Mutable<Integer> mutableSequential = new Mutable<>(), mutableFunctionOrder = new Mutable<>();
    Database databaseOpr = new Database(); Object onDoTransmitted; Success onTransmitSuccess = new Success();
    void updateTxFrequencyForCurrentState() { } void generateFun() { }
    int getReportFromExtraInfo(String s) { return 0; }
    void resetToCQ() { functionOrder=6; toCallsign.callsign="CQ"; }
__METHODS__
    static Map<String,Object> candidate(String call) {
        Map<String,Object> item = new HashMap<>(); item.put("callSign",call); return item;
    }
    static void queue(String call) {
        GeneralVariables.candidateCallSignList_CQME.add(candidate(call));
        GeneralVariables.candidateCallSignList_CQ.add(candidate(call));
    }
    static boolean contains(List<Map<String,Object>> queue,String call) {
        for (Map<String,Object> item : queue) if (call.equalsIgnoreCase((String)item.get("callSign"))) return true;
        return false;
    }
    static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }
    static void assertOtherPreserved(String stage) {
        check(contains(GeneralVariables.candidateCallSignList_CQME,"OTHER"),stage+": other caller lost");
        check(contains(GeneralVariables.candidateCallSignList_CQ,"OTHER"),stage+": other CQ lost");
    }
    static void assertTargetRemoved(String stage) {
        check(!contains(GeneralVariables.candidateCallSignList_CQME,"K1ABC"),stage+": stale caller remains");
        check(!contains(GeneralVariables.candidateCallSignList_CQ,"K1ABC"),stage+": stale CQ remains");
        assertOtherPreserved(stage);
    }
    public static void main(String[] args) {
        CandidateCompletionIntegrationTest h = new CandidateCompletionIntegrationTest();
        GeneralVariables.ft8TransmitSignal = h;
        queue("OTHER"); queue("K1ABC"); queue("k1abc");
        h.setTransmit(new TransmitCallsign(0,0,"K1ABC",0),3,"");
        assertTargetRemoved("select target");
        queue("K1ABC"); h.doComplete(); assertTargetRemoved("receive RR73");
        queue("K1ABC"); h.functionOrder=5; h.finishFinal73(5,"K1ABC",false);
        assertTargetRemoved("send 73");
        check(h.functionOrder == 6 && "CQ".equals(h.toCallsign.callsign),"completed contact did not return to CQ");
        queue("K1ABC"); h.functionOrder=1; h.toCallsign.callsign="K2XYZ";
        h.finishFinal73(5,"K1ABC",false);
        check("K2XYZ".equals(h.toCallsign.callsign) && contains(GeneralVariables.candidateCallSignList_CQME,"K1ABC"),
              "old completion altered a newly selected contact");
    }
}
'''
methods = "\n".join(method(name) for name in (
    "public void setTransmit(",
    "private void removeQueuedCandidate(",
    "private void finishFinal73(",
    "private void doComplete(",
))
harness = harness.replace("__METHODS__", methods)
with tempfile.TemporaryDirectory(prefix="ft8yl-candidate-") as temp:
    directory = Path(temp)
    source = directory / "CandidateCompletionIntegrationTest.java"
    source.write_text(harness)
    subprocess.run([
        "javac", "-Xlint:all", "-Werror", "-d", str(directory), str(source),
        str(PACKAGE / "CandidateQueue.java"), str(PACKAGE / "FinalMessageCompletion.java"),
        str(PACKAGE / "TransmitCallsign.java"),
    ], check=True)
    subprocess.run([
        "java", "-cp", str(directory),
        "radio.yl3ask.ft8yl.ft8transmit.CandidateCompletionIntegrationTest",
    ], check=True)
