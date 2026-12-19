# Quy trình của sếp Codex (một sếp, `gpt-6.2-sol`; thợ `gpt-6-luna`)

Claude Code chỉ giao giai đoạn, đọc báo cáo và quyết định đạt hay trả lại.

## Mỗi giai đoạn
1. Đọc `AGENTS.md`, `docs/product/roadmap.md`, `docs/agents-board.md`. Chỉ làm đúng giai đoạn được giao.
2. Chia task nhỏ cho thợ trong `.codex/agents/`. Không tự viết code. Không tạo thợ dùng model sol.
3. Nhận kết quả, chạy test được tại máy, rồi **tự phản biện**: tìm lỗi build, sai số liệu, lệch spec, test không kiểm được gì. Trả lại thợ tối đa 2 vòng.
4. Ghi báo cáo `docs/reports/stage-<số>.md` rồi dừng. Không tự sang giai đoạn sau.

## Mẫu báo cáo (tiếng Việt, tối đa 40 dòng)
- **Kết luận:** đạt / chưa đạt.
- **Đã làm:** task, thợ, file đổi.
- **Đã kiểm chứng:** lệnh đã chạy và kết quả thật.
- **Tự phản biện:** lỗi tìm ra, đã sửa gì, còn gì.
- **Chưa kiểm chứng:** nêu rõ.
- **Đề nghị commit:** nhánh, file, message theo Conventional Commits trong `AGENTS.md`, mỗi commit một thay đổi.
- **Cần người dùng:** chỉ những việc Codex không làm được.

## Sau khi được duyệt
Agent `push` commit và push theo đề nghị. Gộp vào `main` chỉ khi CI của nhánh xanh.
