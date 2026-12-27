import java.awt.BorderLayout;
import java.awt.Font;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.*;
import javax.sound.sampled.*;
import javax.swing.*;

public class Receiver {
    static volatile boolean conceal = true;

    /** Một lần nghe một kênh; đổi kênh = dừng phiên cũ, tạo phiên mới. */
    static class Session {
        final int channel, jitterMs;
        final NetworkInterface card;
        final MulticastSocket socket;
        final InetSocketAddress group;
        final PrintWriter packetLog, statLog;
        volatile boolean running = true;

        // Các biến dưới đây được bảo vệ bởi synchronized(this)
        final TreeMap<Integer, byte[]> buffer = new TreeMap<>();
        final BitSet seen = new BitSet();
        AudioFormat format;
        String source = "-";
        Integer streamId;
        int frameBytes, first, max, next, target;
        boolean playing;
        long received, outOfOrder, late, duplicate, underrun, overflow, concealed, bad;

        Session(NetworkInterface card, int channel, int jitterMs) throws IOException {
            this.card = card;
            this.channel = channel;
            this.jitterMs = jitterMs;
            group = new InetSocketAddress(Protocol.group(channel), Protocol.PORT);
            socket = new MulticastSocket((SocketAddress) null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(Protocol.PORT));
            socket.joinGroup(group, card);
            new File("logs").mkdirs();
            String stamp = System.currentTimeMillis() + "-ch" + channel;
            packetLog = new PrintWriter("logs/packets-" + stamp + ".csv");
            packetLog.println("seq,send_ms,recv_ms");
            statLog = new PrintWriter("logs/stats-" + stamp + ".csv");
            statLog.println("time_ms,jitter_ms,conceal,received,lost,out_of_order,late,underrun,overflow,buffer_ms");
            new Thread(this::receiveLoop, "nhan").start();
            new Thread(this::playLoop, "phat").start();
        }

        void stop() {
            running = false;
            try { socket.leaveGroup(group, card); } catch (IOException e) { System.err.println(e); }
            socket.close();
        }

        void receiveLoop() {
            byte[] data = new byte[2048];
            DatagramPacket packet = new DatagramPacket(data, data.length);
            while (running) {
                try {
                    packet.setLength(data.length);
                    socket.receive(packet);
                    handle(ByteBuffer.wrap(data, 0, packet.getLength()), packet.getAddress().getHostAddress());
                } catch (IOException e) {
                    if (running) System.err.println("Lỗi nhận: " + e);
                } catch (RuntimeException e) {
                    reject("gói hỏng: " + e);
                }
            }
            packetLog.close();
        }

        synchronized void reject(String why) {
            bad++;
            System.out.println(new Date() + " LOẠI " + why);
        }

        synchronized void handle(ByteBuffer b, String ip) {
            byte[] id = new byte[4];
            if (b.remaining() >= 10) b.get(id);
            if (!Arrays.equals(id, Protocol.ID)) {
                reject("sai định danh từ " + ip);
                return;
            }
            byte type = b.get();
            if (b.get() != channel) return; // Linux có thể giao cả nhóm khác cùng cổng
            int stream = b.getInt();
            if (type == Protocol.FORMAT) {
                if (streamId != null && streamId == stream) return;
                int rate = b.getInt(), bits = b.get(), chans = b.get(), flags = b.get();
                int size = b.getShort();
                AudioFormat f = new AudioFormat(rate, bits, chans, (flags & 1) != 0, (flags & 2) != 0);
                if (size <= 0 || size > Protocol.MAX_PAYLOAD || f.getFrameSize() <= 0 || rate <= 0) {
                    reject("định dạng không hợp lệ");
                    return;
                }
                // Nguồn mới: xóa trạng thái cũ
                streamId = stream;
                format = f;
                frameBytes = size;
                source = ip;
                buffer.clear();
                seen.clear();
                playing = false;
                received = outOfOrder = late = duplicate = underrun = overflow = concealed = 0;
                target = Math.max(1, (int) Math.ceil(jitterMs / frameMs()));
            } else if (type == Protocol.AUDIO && streamId != null && streamId == stream) {
                int seq = b.getInt();
                long sent = b.getLong();
                byte[] pcm = new byte[b.getShort()];
                b.get(pcm);
                packetLog.println(seq + "," + sent + "," + System.currentTimeMillis());
                if (received == 0) first = max = next = seq;
                if (seq < first) { late++; return; }
                if (seen.get(seq - first)) { duplicate++; return; }
                seen.set(seq - first);
                received++;
                if (seq < max) outOfOrder++;
                max = Math.max(max, seq);
                if (seq < next) late++; // đến muộn: bỏ
                else buffer.put(seq, pcm);
            }
        }

        double frameMs() {
            return frameBytes * 1000.0 / (format.getFrameSize() * format.getFrameRate());
        }

        /** Lấy khung tiếp theo để phát; null nếu đang chờ đệm. */
        synchronized byte[] take(byte[] last, int[] repeats) {
            if (!playing) {
                if (buffer.size() < target) return null;
                playing = true;
                next = buffer.firstKey();
            }
            if (buffer.isEmpty()) { // ngắt quãng: đệm lại từ đầu
                underrun++;
                playing = false;
                return null;
            }
            while (buffer.size() > target * 2) { // nguồn gửi nhanh: bỏ khung cũ
                next = buffer.pollFirstEntry().getKey() + 1;
                overflow++;
            }
            byte[] pcm = buffer.remove(next++);
            if (pcm != null) {
                repeats[0] = 0;
                return pcm;
            }
            concealed++;
            if (conceal && last != null && repeats[0]++ < 3) return last; // lặp tối đa 3 khung
            byte[] silence = new byte[frameBytes];
            if (format.getEncoding() == AudioFormat.Encoding.PCM_UNSIGNED) Arrays.fill(silence, (byte) 128);
            return silence;
        }

        void playLoop() {
            SourceDataLine line = null;
            AudioFormat opened = null;
            byte[] last = null;
            int[] repeats = {0};
            try {
                while (running) {
                    AudioFormat f;
                    synchronized (this) { f = format; }
                    if (f != null && f != opened) {
                        if (line != null) line.close();
                        line = AudioSystem.getSourceDataLine(f);
                        line.open(f, (int) (f.getFrameRate() / 10) * f.getFrameSize()); // ~100 ms
                        line.start();
                        opened = f;
                        last = null;
                    }
                    byte[] pcm = f == null ? null : take(last, repeats);
                    if (pcm == null) Thread.sleep(5);
                    else {
                        line.write(pcm, 0, pcm.length - pcm.length % f.getFrameSize());
                        if (repeats[0] == 0) last = pcm;
                    }
                }
            } catch (Exception e) {
                System.err.println("Lỗi phát âm thanh: " + e);
            } finally {
                if (line != null) line.close();
            }
        }

        synchronized String report() {
            if (format == null) return "Đang chờ gói định dạng...\nGói bị loại: " + bad;
            long expected = received == 0 ? 0 : max - first + 1L, lost = expected - received;
            int bufMs = (int) (buffer.size() * frameMs());
            statLog.println(System.currentTimeMillis() + "," + jitterMs + "," + conceal + "," + received + ","
                    + lost + "," + outOfOrder + "," + late + "," + underrun + "," + overflow + "," + bufMs);
            statLog.flush();
            return String.format("Nguồn: %s%nĐịnh dạng: %s%n%nNhận: %d%nMất: %d (%.2f%%)%nSai thứ tự: %d%n"
                    + "Đến muộn: %d%nTrùng: %d%nKhung được che: %d%nNgắt quãng: %d%nBỏ do tràn đệm: %d%n"
                    + "Mức đệm: %d ms / %d ms%nBỏ lỡ trước khi vào: %d gói%nGói bị loại: %d",
                    source, format, received, lost, expected == 0 ? 0 : 100.0 * lost / expected, outOfOrder,
                    late, duplicate, concealed, underrun, overflow, bufMs, jitterMs, first, bad);
        }
    }

    static Session session;

    public static void main(String[] args) throws Exception {
        ArrayList<NetworkInterface> cards = Protocol.cards();
        SwingUtilities.invokeLater(() -> {
            JComboBox<String> cardBox = new JComboBox<>();
            for (NetworkInterface ni : cards) cardBox.addItem(Protocol.describe(ni));
            JComboBox<String> channelBox = new JComboBox<>(new String[]{"Kênh 1", "Kênh 2"});
            JSpinner jitter = new JSpinner(new SpinnerNumberModel(200, 100, 500, 50));
            JCheckBox concealBox = new JCheckBox("Che lỗi (lặp khung)", true);
            JButton join = new JButton("Nghe"), leave = new JButton("Dừng");
            JTextArea view = new JTextArea(18, 70);
            view.setEditable(false);
            view.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));

            Runnable stop = () -> {
                if (session != null) session.stop();
                session = null;
            };
            Runnable start = () -> {
                stop.run();
                try {
                    session = new Session(cards.get(cardBox.getSelectedIndex()),
                            channelBox.getSelectedIndex() + 1, (Integer) jitter.getValue());
                } catch (Exception e) {
                    view.setText("Không tham gia được nhóm: " + e);
                }
            };
            join.addActionListener(e -> start.run());
            leave.addActionListener(e -> { stop.run(); view.setText("Đã rời nhóm."); });
            channelBox.addActionListener(e -> { if (session != null) start.run(); });
            concealBox.addActionListener(e -> conceal = concealBox.isSelected());
            new javax.swing.Timer(1000, e -> { if (session != null) view.setText(session.report()); }).start();

            JPanel top = new JPanel();
            top.add(channelBox);
            top.add(new JLabel("Đệm (ms):"));
            top.add(jitter);
            top.add(concealBox);
            top.add(join);
            top.add(leave);
            JFrame frame = new JFrame("Radio nội bộ - Nhóm 08");
            JPanel north = new JPanel(new BorderLayout());
            north.add(cardBox, BorderLayout.NORTH);
            north.add(top, BorderLayout.SOUTH);
            frame.add(north, BorderLayout.NORTH);
            frame.add(new JScrollPane(view));
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.pack();
            frame.setVisible(true);
        });
    }
}
