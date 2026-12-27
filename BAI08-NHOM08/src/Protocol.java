import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Tham số nhóm 08 và phần đầu gói tin (big-endian). */
final class Protocol {
    static final byte[] ID = "M081".getBytes(StandardCharsets.US_ASCII);
    static final int PORT = 5080;
    static final byte AUDIO = 1, FORMAT = 2;
    static final int MAX_PAYLOAD = 1400; // tránh phân mảnh IP

    static InetAddress group(int channel) throws UnknownHostException {
        return InetAddress.getByName("239.255.8." + channel);
    }

    static ByteBuffer header(int size, byte type, int channel, int streamId) {
        return ByteBuffer.allocate(size).put(ID).put(type).put((byte) channel).putInt(streamId);
    }

    static ArrayList<NetworkInterface> cards() throws SocketException {
        ArrayList<NetworkInterface> list = new ArrayList<>();
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces()))
            if (ni.isUp() && ni.supportsMulticast() && !ni.isLoopback()
                    && ni.getInetAddresses().hasMoreElements()) list.add(ni);
        return list;
    }

    static String describe(NetworkInterface ni) {
        String ip = "";
        for (InetAddress a : Collections.list(ni.getInetAddresses()))
            if (a instanceof Inet4Address) ip = a.getHostAddress();
        return ni.getName() + " | " + ip + " | " + ni.getDisplayName();
    }
}
