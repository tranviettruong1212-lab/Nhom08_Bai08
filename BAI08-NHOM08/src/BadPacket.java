import java.net.*;

/** Gửi 10 gói sai định danh để kiểm thử: BadPacket <số card> */
public class BadPacket {
    public static void main(String[] args) throws Exception {
        MulticastSocket s = new MulticastSocket();
        s.setNetworkInterface(Protocol.cards().get(Integer.parseInt(args[0])));
        byte[] data = "XXXX-goi-sai-dinh-danh".getBytes("US-ASCII");
        for (int i = 0; i < 10; i++)
            s.send(new DatagramPacket(data, data.length, Protocol.group(1), Protocol.PORT));
        s.close();
    }
}
