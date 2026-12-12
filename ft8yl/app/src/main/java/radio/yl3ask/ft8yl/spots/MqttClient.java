package radio.yl3ask.ft8yl.spots;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * A minimal MQTT 3.1.1 subscriber: connect with a clean session, subscribe and unsubscribe at
 * QoS 0, receive PUBLISH packets and keep the connection alive. Nothing is published; there is no
 * login (PSK Reporter's feed is read-only and anonymous).
 */
public final class MqttClient implements Closeable {
    public interface Listener {
        void onMessage(String topic, byte[] payload);
    }

    private final Socket socket;
    private final OutputStream out;
    private final DataInputStream in;
    private int packetId;

    private MqttClient(Socket socket) throws IOException {
        this.socket = socket;
        this.out = socket.getOutputStream();
        this.in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
    }

    /** Sends CONNECT on a connected socket and waits for the broker's CONNACK. */
    public static MqttClient connect(Socket socket, String clientId, int keepAliveSeconds) throws IOException {
        MqttClient client = new MqttClient(socket);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeString(body, "MQTT");
        body.write(4);                   // protocol level 3.1.1
        body.write(0x02);                // clean session, no will, no login
        body.write(keepAliveSeconds >> 8);
        body.write(keepAliveSeconds & 0xff);
        writeString(body, clientId);
        client.send(0x10, body.toByteArray());
        int type = client.in.readUnsignedByte();
        int length = readRemainingLength(client.in);
        byte[] ack = new byte[length];
        client.in.readFully(ack);
        if (type != 0x20 || length != 2) throw new IOException("no CONNACK from the broker");
        if (ack[1] != 0) throw new IOException("broker refused the connection (code " + ack[1] + ")");
        return client;
    }

    public synchronized void subscribe(List<String> topics) throws IOException {
        if (topics.isEmpty()) return;
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writePacketId(body);
        for (String topic : topics) {
            writeString(body, topic);
            body.write(0); // QoS 0
        }
        send(0x82, body.toByteArray());
    }

    public synchronized void unsubscribe(List<String> topics) throws IOException {
        if (topics.isEmpty()) return;
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writePacketId(body);
        for (String topic : topics) writeString(body, topic);
        send(0xa2, body.toByteArray());
    }

    public synchronized void ping() throws IOException {
        send(0xc0, new byte[0]);
    }

    /** Reads packets until the connection ends, handing PUBLISH payloads to the listener. */
    public void readLoop(Listener listener) throws IOException {
        while (true) {
            int header;
            try {
                header = in.readUnsignedByte();
            } catch (EOFException e) {
                throw new IOException("broker closed the connection");
            }
            byte[] packet = new byte[readRemainingLength(in)];
            in.readFully(packet);
            if ((header & 0xf0) != 0x30) continue; // SUBACK, UNSUBACK, PINGRESP: nothing to do
            int topicLength = ((packet[0] & 0xff) << 8) | (packet[1] & 0xff);
            String topic = new String(packet, 2, topicLength, StandardCharsets.UTF_8);
            int start = 2 + topicLength + (((header >> 1) & 3) > 0 ? 2 : 0); // QoS > 0 carries a packet id
            byte[] payload = new byte[packet.length - start];
            System.arraycopy(packet, start, payload, 0, payload.length);
            listener.onMessage(topic, payload);
        }
    }

    @Override
    public void close() throws IOException {
        try {
            synchronized (this) { send(0xe0, new byte[0]); } // DISCONNECT
        } catch (IOException ignored) {
            // the socket may already be gone
        } finally {
            socket.close();
        }
    }

    private void writePacketId(ByteArrayOutputStream body) {
        packetId = packetId % 0xffff + 1;
        body.write(packetId >> 8);
        body.write(packetId & 0xff);
    }

    private void send(int header, byte[] body) throws IOException {
        ByteArrayOutputStream packet = new ByteArrayOutputStream(body.length + 5);
        packet.write(header);
        writeRemainingLength(packet, body.length);
        packet.write(body, 0, body.length);
        out.write(packet.toByteArray());
        out.flush();
    }

    static void writeRemainingLength(ByteArrayOutputStream out, int length) {
        do {
            int digit = length % 128;
            length /= 128;
            out.write(length > 0 ? digit | 0x80 : digit);
        } while (length > 0);
    }

    static int readRemainingLength(DataInputStream in) throws IOException {
        int value = 0, multiplier = 1;
        for (int i = 0; i < 4; i++) {
            int digit = in.readUnsignedByte();
            value += (digit & 0x7f) * multiplier;
            if ((digit & 0x80) == 0) return value;
            multiplier *= 128;
        }
        throw new IOException("malformed MQTT packet length");
    }

    private static void writeString(ByteArrayOutputStream out, String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        out.write(bytes.length >> 8);
        out.write(bytes.length & 0xff);
        out.write(bytes, 0, bytes.length);
    }
}
