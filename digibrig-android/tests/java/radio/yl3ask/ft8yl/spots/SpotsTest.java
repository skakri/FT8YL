package radio.yl3ask.ft8yl.spots;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class SpotsTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        // MQTT remaining length: 1-4 bytes, 7 bits each.
        for (int length : new int[]{0, 127, 128, 16_383, 16_384, 2_097_151, 2_097_152}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MqttClient.writeRemainingLength(out, length);
            int read = MqttClient.readRemainingLength(new DataInputStream(new ByteArrayInputStream(out.toByteArray())));
            check(read == length, "length " + length + " read back as " + read);
        }

        check("20m".equals(PskTopics.band(14_074_000)) && "40m".equals(PskTopics.band(7_074_000))
                && "6m".equals(PskTopics.band(50_313_000)) && PskTopics.band(5_000_000) == null, "band names");

        List<String> around = PskTopics.squaresAround("KO26");
        check(around.size() == 9 && around.containsAll(Arrays.asList("KO15", "KO26", "KO37", "KO35", "KO17")),
                "squares around KO26: " + around);
        List<String> corner = PskTopics.squaresAround("AA00");
        check(corner.size() == 6 && corner.contains("RA90") && corner.contains("AA01"), "wrap and pole: " + corner);
        List<String> topics = PskTopics.forUser("20m", "FT8", "f/m0lte/p", "ko26ab");
        check(topics.get(0).equals("pskr/filter/v2/20m/FT8/F.M0LTE.P/#"), "own callsign topic " + topics.get(0));
        check(topics.contains("pskr/filter/v2/20m/FT8/+/+/KO26/#") && topics.size() == 10, "area topics " + topics);
        check(PskTopics.forUser(null, "FT8", "YL3ASK", "KO26").isEmpty(), "unknown band subscribed");

        Spot spot = Spot.parse("{\"sq\":75156832672,\"f\":14075528,\"md\":\"FT8\",\"rp\":4,\"t\":1795388475,"
                + "\"t_tx\":1795388460,\"sc\":\"PP2CS\",\"sl\":\"GH53nw76\",\"rc\":\"N9EAT\",\"rl\":\"EN41WT\","
                + "\"sa\":108,\"ra\":291,\"b\":\"20m\"}");
        check(spot != null && spot.sequence == 75156832672L && spot.hz == 14075528 && spot.snr == 4
                && spot.time == 1795388460L && "PP2CS".equals(spot.sender) && "EN41WT".equals(spot.receiverLocator),
                "spot fields");
        Spot noTx = Spot.parse("{\"sq\":1,\"rp\":-21,\"t\":100,\"sc\":\"A\",\"rc\":\"B\",\"rl\":\"KO26\"}");
        check(noTx != null && noTx.time == 100 && noTx.snr == -21, "time without t_tx");
        Spot noSnr = Spot.parse("{\"sq\":1,\"t\":100,\"sc\":\"A\",\"rc\":\"B\",\"rl\":\"KO26\"}");
        check(noSnr != null && noSnr.snr == Spot.NO_SNR, "a missing report is not 0 dB");
        check(Spot.parse("{\"sq\":1,\"t\":100,\"sc\":\"A\",\"rc\":\"B\"}") == null, "spot without a receiver locator");

        // A whole session against a fake broker.
        try (ServerSocket server = new ServerSocket(0)) {
            List<String> seen = Collections.synchronizedList(new ArrayList<>());
            Thread broker = new Thread(() -> {
                try (Socket s = server.accept()) {
                    DataInputStream in = new DataInputStream(s.getInputStream());
                    OutputStream out = s.getOutputStream();
                    seen.add(packet(in));                         // CONNECT
                    out.write(new byte[]{0x20, 2, 0, 0});          // CONNACK accepted
                    seen.add(packet(in));                         // SUBSCRIBE
                    out.write(new byte[]{(byte) 0x90, 3, 0, 1, 0}); // SUBACK
                    byte[] topic = "pskr/filter/v2/20m/FT8/X".getBytes(StandardCharsets.US_ASCII);
                    byte[] payload = "{\"sq\":7}".getBytes(StandardCharsets.US_ASCII);
                    ByteArrayOutputStream publish = new ByteArrayOutputStream();
                    publish.write(0x30);
                    MqttClient.writeRemainingLength(publish, 2 + topic.length + payload.length);
                    publish.write(0);
                    publish.write(topic.length);
                    publish.write(topic);
                    publish.write(payload);
                    out.write(publish.toByteArray());
                    out.flush();
                } catch (IOException e) {
                    seen.add("broker error " + e);
                }
            });
            broker.start();
            MqttClient client = MqttClient.connect(new Socket("127.0.0.1", server.getLocalPort()), "FT8YL-TEST-1", 60);
            client.subscribe(Collections.singletonList("pskr/filter/v2/20m/FT8/+/+/KO26/#"));
            List<String> received = new ArrayList<>();
            try {
                client.readLoop((t, p) -> received.add(t + " " + new String(p, StandardCharsets.US_ASCII)));
                throw new AssertionError("read loop ended without an error");
            } catch (IOException expected) {
                // the broker hung up after one message
            }
            broker.join(2000);
            check(seen.get(0).contains("MQTT") && seen.get(0).contains("FT8YL-TEST-1"), "CONNECT: " + seen.get(0));
            check(seen.get(1).contains("pskr/filter/v2/20m/FT8/+/+/KO26/#"), "SUBSCRIBE: " + seen.get(1));
            check(received.equals(Collections.singletonList("pskr/filter/v2/20m/FT8/X {\"sq\":7}")), "PUBLISH: " + received);
        }
        System.out.println("Spots passed");
    }

    /** One packet as text, for checking what the client sent. */
    private static String packet(DataInputStream in) throws IOException {
        in.readUnsignedByte();
        byte[] body = new byte[MqttClient.readRemainingLength(in)];
        in.readFully(body);
        return new String(body, StandardCharsets.ISO_8859_1);
    }

}
