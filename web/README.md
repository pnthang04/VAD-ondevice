# VAD Studio

[Mở Studio](https://pnthang04.github.io/VAD-ondevice/). Bản tự dựng cần HTTPS hoặc localhost. Chọn **Trực tiếp** để thử mic, hoặc **Tệp âm thanh** để chọn tệp, ghi 10 giây và thử hai đoạn giọng tiếng Việt tổng hợp. Trình duyệt giữ audio trong bộ nhớ phiên. Có thể nghe từng đoạn, so sánh bản đầy đủ với bản cắt và xuất WAV, JSON hoặc SRT.

Phần **Độ nhạy** có các cấu hình sẵn và bốn thanh chỉnh: ngưỡng bắt đầu, ngưỡng kết thúc, **Chờ im lặng** (32–1.920 ms) và **Đệm hai đầu** (0–480 ms). Chỉnh lại không cần phân tích lại tệp. Chọn **Ít báo nhầm** khi nền có nhạc hoặc tiếng ồn, xem [số đo](../docs/benchmarks.md#cấu-hình-ít-báo-nhầm).

Trên iPhone, mở Studio trong Safari và dùng **Chia sẻ → Thêm vào MH chính**. Trên Chromium, nút **Cài ứng dụng** xuất hiện khi trình duyệt cung cấp lời mời cài đặt. Chờ lượt mở đầu tải xong tài nguyên để sử dụng offline.

## Build và kiểm thử trên CI

Workflow **Web** chạy unit test, dựng bản tĩnh, chạy Chromium với mic giả, kiểm parity, quyền mic, offline, kích thước màn hình và xuất tệp. Artifact **web-demo** chứa ảnh, video và GIF. Các lần chạy từ `main` và `thang/dev/web` cập nhật ảnh và GIF trên `ci/demo-assets`.

Lệnh CI lần lượt là `node --test web/test/*.test.mjs`, `node web/build.mjs --test`, `node web/.tools/playwright-core/cli.js install --with-deps chromium` và `node web/test/browser.mjs`. Build dùng Node 22, Python 3, tar, eSpeak NG và FFmpeg. Thư mục xuất bản là `web/dist`. Trang còn phục vụ kho Maven của SDK Android tại `/maven`, dựng từ các bản trên GitHub Releases. Chọn **GitHub Actions** làm nguồn triển khai trong **Settings → Pages** của repo.

## Phạm vi kết quả

Giới hạn phiên mic trực tiếp là 10 phút. Studio nhận WAV PCM 16-bit mono hoặc stereo, 16–192 kHz, tối đa 60 MiB và 15 phút. Studio kiểm giới hạn trước khi phân tích và đọc từng khối PCM. Bản gốc và WAV cắt giữ nguyên số kênh. Khi có phiên bản mới, bấm **Cập nhật ngay**. Nếu tab ra nền hoặc mic bị ngắt, Studio dừng thu, giải phóng mic và giữ lại phần đã ghi. Nếu máy xử lý không kịp, phiên thu bị hủy.

Bản thu nhỏ được tự tăng âm khi nghe, tối đa 30 dB, có bộ giới hạn để tránh vỡ tiếng. Chỉnh thêm bằng **Âm lượng nghe**. Tệp xuất và kết quả phân tích dùng âm thanh gốc.

Thời gian nạp gồm đọc model và khởi tạo phiên WASM. p50/p95 và hệ số thời gian thực dùng thời gian xử lý model và ghi nhận kết quả từng frame trong Worker, tính riêng với thu mic, FIR và hiển thị. Hệ số bằng tổng thời gian xử lý chia thời lượng audio. Mốc đoạn dùng giây tính từ đầu nguồn, gồm cả đoạn đóng khi hết nguồn. SRT ghi số đoạn, không tạo bản chép lời.

Silero phát hiện giọng của mọi người nghe được, gồm tiếng người bên cạnh. Kết quả ViYT-Diar trong repo dùng nhãn công bố và chưa xác định nguồn từng báo nhầm.

