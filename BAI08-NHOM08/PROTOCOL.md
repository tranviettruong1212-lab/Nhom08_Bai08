# Giao thức nhóm 08 (BT04)
Kênh 1: 239.255.8.1, kênh 2: 239.255.8.2; UDP 5080; TTL 1; số nguyên big-endian.
Không dùng unicast (cổng 5081 để dành). Mọi gói đều gửi multicast.

Phần đầu chung (10 byte): định danh "M081" (4, ASCII) | loại (1) | mã kênh (1) | ID luồng (4, int ngẫu nhiên mỗi lần chạy Sender)

AUDIO (loại 1): số thứ tự (4, int) | thời điểm gửi ms (8, long) | độ dài n (2, short) | PCM (n ≤ 1400)

FORMAT (loại 2, mỗi 500 ms, tổng 19 byte): tần số (4, int) | số bit (1) | số kênh âm thanh (1) | cờ (1: bit0 signed, bit1 big-endian) | số byte mỗi khung (2, short)

Khung dài tối đa 20 ms và tối đa 1400 byte (WAV 44,1 kHz stereo: khoảng 7,9 ms) để tránh phân mảnh IP.

Luồng của Receiver: luồng nhận, luồng phát, luồng giao diện (Swing).
