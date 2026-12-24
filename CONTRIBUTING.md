# Đóng góp

Báo lỗi và đề xuất qua [Issues](https://github.com/pnthang04/VAD-ondevice/issues). Khi báo lỗi thu âm, ghi rõ model máy, phiên bản Android, mã `RealtimeVadException.code` và cách tái hiện. Không đính kèm bản ghi giọng nói của người khác khi chưa được họ đồng ý.

## Gửi thay đổi

1. Tạo nhánh từ `main`, mỗi pull request làm một việc.
2. Thêm test cho hành vi mới. Thay đổi thuật toán cần cập nhật cả bản tham chiếu Python và `testvectors/`, vì các nền tảng phải cho cùng kết quả.
3. Chạy test của phần đã sửa theo mục **Phát triển** trong [README](README.md). CI chạy lại toàn bộ, gồm kiểm thử trên emulator.
4. Commit theo Conventional Commits, một dòng tiếng Anh, ví dụ `fix(android): release the recorder after a route change`.

Số liệu trong tài liệu phải kèm cách đo và chạy lại được. Không commit audio tải về hoặc tự thu.
