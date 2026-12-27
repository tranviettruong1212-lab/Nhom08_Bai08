# Radio nội bộ multicast - Nhóm 08 (cần JDK 11+)
Chạy từ thư mục gốc:

    javac -encoding UTF-8 -d out src/*.java
    java -cp out Sender                      (liệt kê card)
    java -cp out Sender 0 1 nhac.wav         (kênh 1: tệp WAV PCM)
    java -cp out Sender 0 2 mic              (kênh 2: micro)
    java -cp out Receiver
    java -cp out BadPacket 0

Tham số thêm của Sender: tốc độ (2 hoặc 0.5), TTL (0 hoặc 1).
Tường lửa Windows (Administrator):

    netsh advfirewall firewall add rule name="BAI08-M08" dir=in action=allow protocol=UDP localport=5080

Mất gói: clumsy trên máy nhận, lọc `udp.DstPort == 5080`, Drop 15%.
Wireshark: `udp.port == 5080` và `igmp`.
Đổi thời gian đệm: chỉnh ô "Đệm" rồi bấm "Nghe" lại.

## Kịch bản kiểm thử (ghi kết quả thực tế vào báo cáo sau khi chạy)
| Mã | Kịch bản | Kết quả mong đợi |
|---|---|---|
| TC01 | 3 máy cùng nghe kênh 1 | Cả 3 phát được |
| TC02 | Một máy vào giữa chừng | Tự cấu hình định dạng, phát đúng |
| TC03 | Mất gói 15% | Tỉ lệ mất gần 15%, còn nghe được |
| TC04 | Gửi tốc độ 2 | Đệm đầy, tăng "Bỏ do tràn đệm" |
| TC05 | Gửi tốc độ 0.5 | Ngắt quãng liên tục |
| TC06 | Chạy BadPacket (lỗi) | "Gói bị loại" tăng 10, có log ở console |
| TC07 | Chọn sai card (lỗi) | Không nhận được âm thanh |
| TC08 | Đổi kênh khi đang phát | Rời nhóm cũ, nghe kênh mới |
| TC09 | TTL = 0 | Máy khác không nhận |
| TC10 | Che lỗi bật/tắt ở 15% | Bật nghe đỡ đứt hơn |

Bảng đệm: đo 100, 200, 500 ms, mỗi mức 3 lần (cột underrun trong logs/stats-*.csv).
Độ trễ tính từ send_ms và recv_ms chỉ đúng khi đồng hồ các máy đã đồng bộ.
