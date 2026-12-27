import java.io.File;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.LockSupport;
import javax.sound.sampled.*;

public class Sender {
    static AudioInputStream open(String src) throws Exception {
        if (!src.equalsIgnoreCase("mic")) return AudioSystem.getAudioInputStream(new File(src));
        AudioFormat f = new AudioFormat(16000, 16, 1, true, false);
        TargetDataLine line = AudioSystem.getTargetDataLine(f);
        line.open(f, 3200);
        line.start();
        return new AudioInputStream(line);
    }

    public static void main(String[] args) throws Exception {
        ArrayList<NetworkInterface> cards = Protocol.cards();
        if (args.length < 3) {
            System.out.println("Cách dùng: Sender <số card> <kênh 1|2> <file.wav|mic> [tốc độ=1.0] [ttl=1]");
            for (int i = 0; i < cards.size(); i++)
                System.out.println("  " + i + ": " + Protocol.describe(cards.get(i)));
            return;
        }
        int channel = Integer.parseInt(args[1]);
        boolean mic = args[2].equalsIgnoreCase("mic");
        double speed = args.length > 3 ? Double.parseDouble(args[3]) : 1.0;

        MulticastSocket socket = new MulticastSocket();
        socket.setNetworkInterface(cards.get(Integer.parseInt(args[0])));
        socket.setTimeToLive(args.length > 4 ? Integer.parseInt(args[4]) : 1);
        InetAddress group = Protocol.group(channel);

        AudioInputStream in = open(args[2]);
        AudioFormat f = in.getFormat();
        boolean signed = f.getEncoding() == AudioFormat.Encoding.PCM_SIGNED;
        if (!signed && f.getEncoding() != AudioFormat.Encoding.PCM_UNSIGNED)
            throw new IllegalArgumentException("Chỉ hỗ trợ WAV PCM");
        int rate = (int) f.getSampleRate(), sampleSize = f.getFrameSize();
        // Tối đa 20 ms âm thanh và không quá 1400 byte mỗi gói
        int frameBytes = Math.min(rate / 50 * sampleSize, Protocol.MAX_PAYLOAD / sampleSize * sampleSize);

        int streamId = ThreadLocalRandom.current().nextInt();
        byte[] pcm = new byte[frameBytes];
        int seq = 0;
        long next = System.nanoTime(), lastFormat = 0, lastReport = next, bytes = 0;
        System.out.println("Phát " + f + " -> " + group.getHostAddress() + ":" + Protocol.PORT);

        while (true) {
            long now = System.currentTimeMillis();
            if (now - lastFormat >= 500) { // gói mô tả định dạng, cho máy vào sau
                ByteBuffer b = Protocol.header(19, Protocol.FORMAT, channel, streamId);
                b.putInt(rate).put((byte) f.getSampleSizeInBits()).put((byte) f.getChannels());
                b.put((byte) ((signed ? 1 : 0) | (f.isBigEndian() ? 2 : 0))).putShort((short) frameBytes);
                socket.send(new DatagramPacket(b.array(), b.position(), group, Protocol.PORT));
                lastFormat = now;
            }
            int n = in.readNBytes(pcm, 0, frameBytes);
            if (n <= 0) { // hết tệp: phát lại từ đầu
                in.close();
                in = open(args[2]);
                continue;
            }
            ByteBuffer b = Protocol.header(24 + n, Protocol.AUDIO, channel, streamId);
            b.putInt(seq++).putLong(System.currentTimeMillis()).putShort((short) n).put(pcm, 0, n);
            socket.send(new DatagramPacket(b.array(), b.position(), group, Protocol.PORT));
            bytes += b.position();

            if (!mic) { // điều tốc theo bitrate (micro tự giữ nhịp)
                next += (long) (n / sampleSize * 1e9 / rate / speed);
                long wait;
                while ((wait = next - System.nanoTime()) > 0) LockSupport.parkNanos(wait);
            }
            long t = System.nanoTime();
            if (t - lastReport >= 5_000_000_000L) {
                System.out.printf("seq=%d  %.1f kbit/s (dữ liệu UDP)%n", seq, bytes * 8e6 / (t - lastReport));
                lastReport = t;
                bytes = 0;
            }
        }
    }
}
