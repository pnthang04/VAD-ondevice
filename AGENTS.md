# AGENTS.md — quy định cho mọi agent làm việc trong repo này

Dự án: VAD (Voice Activity Detection) chạy hoàn toàn on-device trên điện thoại, ưu tiên tiếng Việt.

## Phân vai
| Agent | Việc | Ghi chú |
|---|---|---|
| Claude Code | Điều phối: chia việc, giao việc, soát kết quả, commit, push | Không tự viết code tính năng, để tiết kiệm token |
| Codex CLI | Viết code, test, phản biện, tải dữ liệu | Mặc định `gpt-6-luna`, xem bảng dưới |
| Antigravity CLI (`agy`) | Review độc lập, chỉ đọc | `agy --mode plan --print "<yêu cầu>"` |

## Tổ chức Codex
Claude Code chỉ giao giai đoạn và duyệt báo cáo. **Một sếp** (`gpt-6.2-sol`) tự chia việc cho thợ, tự phản biện và báo cáo theo `docs/agents-lead.md`. Thợ dùng `gpt-6-luna`. Người dùng chỉ nhận kết quả.

| Thợ (`gpt-6-luna`) | Phạm vi | Nhánh |
|---|---|---|
| `fe` | `android/sample/` | `thang/dev/fe` |
| `be` | `android/vad/`, `ios/`, CI (không có server, BE là lõi on-device) | `thang/dev/adr`, `thang/dev/ios` |
| `web` | `web/`, CI Web | `thang/dev/web` |
| `ai` | `reference/`, `data/`, `docs/` | `thang/dev/ml` |
| `tester` | file test | theo phần được test |
| `release` | `docs/releases.md`: phiên bản, ghi chú phát hành, checklist | `main` |

- **Giao việc:** mỗi task nhỏ, rõ file và tiêu chí đạt, vì Luna làm tốt nhất với đề bài hẹp.
- **Giao việc cho nhau:** ghi một dòng vào `docs/agents-board.md`; sếp đọc và phân lại.
- **Git:** agent `push` (`gpt-6-luna`) commit và push, chạy `-s danger-full-access` vì sandbox không ghi được `.git` (người dùng yêu cầu). Agent này chỉ chạy lệnh git cần cho đúng task: không force push, không viết lại lịch sử, không đổi git config, không đọc thông tin đăng nhập, không `git add -A`. Mọi agent khác giữ sandbox và không commit.
- **Usage:** trước mỗi đợt giao việc chạy `python .codex/codex_usage.py`. Cửa sổ 5 giờ trên 70%: chỉ gọi 1 sếp và không tăng effort. Trên 90% hoặc tuần trên 80%: dừng và báo người dùng.
- **Nhiều tài khoản:** tài khoản 2 dùng `CODEX_HOME=~/.codex-acc2` (người dùng tự đăng nhập), chạy kèm `-c windows.sandbox='elevated'`. Ngưỡng ở trên áp dụng riêng cho từng tài khoản. Không đọc hay sao chép file đăng nhập.

## Đọc trước khi làm
1. `docs/roadmap.md`: mục tiêu, kiến trúc, milestone.
2. `docs/spec.md`: hợp đồng kỹ thuật (audio, frame, ngưỡng, API). Muốn đổi thì ghi lý do vào mục "Changelog" và báo lại.

## Quy tắc làm việc
- Tự quyết định các chi tiết trong phạm vi task, ghi lại lựa chọn trong báo cáo.
- Chỉ sửa trong thư mục được giao. Nhiều agent chạy song song không được đụng cùng file.
- Chỉ trưởng phòng push (Codex) và Claude Code được commit, push. Các agent khác thì không.
- Không cài phần mềm vào máy người dùng khi chưa được đồng ý.
- Không thêm dependency nặng nếu chưa ghi vào `docs/roadmap.md`.
- Xử lý audio phải deterministic: cùng input, cùng output.
- Test phải chạy thật. Không bịa số liệu; phần chưa build, chưa đo thì ghi rõ.
- Báo cáo cuối ngắn gọn: đã làm gì, file nào đổi, cách chạy, việc còn lại.

## Ưu tiên kỹ thuật
- Tối ưu cho điện thoại trước: độ trễ, CPU, pin, bộ nhớ. Android trước, iOS sau.
- Tiếng Việt: test set và việc chỉnh ngưỡng phải dựa trên giọng nói tiếng Việt.
- Model: Silero VAD (MIT), đặt tại `models/silero_vad.onnx`.

## Dữ liệu
- Được tự tải dữ liệu công khai để test. Chỉ dùng nguồn có giấy phép rõ ràng, không cần đăng nhập hay token.
- Ghi nguồn, giấy phép, cách tải vào `docs/data.md`.
- Không commit file audio tải về hoặc tự thu. Không chạy script đi kèm dataset.
- Giọng nói thu từ người thật là dữ liệu cá nhân: không đưa ra khỏi máy.

## Git
- Commit theo chuẩn Conventional Commits, viết như một lập trình viên: `type(scope): summary`.
  - `type`: `feat`, `fix`, `perf`, `refactor`, `test`, `docs`, `build`, `ci`, `chore`.
  - `scope`: `android`, `ios`, `sample`, `reference`, `eval`, `data`, `spec`, `release`, `agents`, `web`, `notes`.
  - `summary`: tiếng Anh, thể mệnh lệnh, chữ thường, không dấu chấm cuối, cả dòng tối đa 72 ký tự.
  - Ví dụ: `fix(android): align sample minSdk with vad library`.
- Chỉ một dòng tiêu đề: không mô tả, **không có `Co-Authored-By`**.
- Mỗi commit một thay đổi có nghĩa: tách tính năng, sửa lỗi, test, CI. Không gom nhiều việc, không commit "thử lại" lặt vặt: kiểm tra xong mới commit.
- Không ghi mã giai đoạn (`M0`, `M1`) hay tên agent vào message.
- Commit thường xuyên rồi push lên nhánh dev tương ứng:

| Nhánh | Phạm vi |
|---|---|
| `thang/dev/adr` | thư viện Android (`android/`, trừ `android/sample/`), CI Android |
| `thang/dev/fe` | giao diện app mẫu (`android/sample/`), dựa trên `thang/dev/adr` |
| `thang/dev/ios` | `ios/`, CI iOS |
| `thang/dev/ml` | `reference/`, `data/`, `docs/` |
| `thang/dev/web` | `web/`, CI Web |

- Chỉ gộp vào `main` sau khi test đạt. Riêng file quy định (`AGENTS.md`, `CLAUDE.md`, `docs/agents-lead.md`, `docs/agents-board.md`) commit thẳng vào `main`.
- Dùng đúng cấu hình git sẵn có của máy, không ghi đè tác giả.
- Không force push, không viết lại lịch sử khi chưa được yêu cầu.

## Ngôn ngữ
- Trả lời người dùng và tài liệu (README, PLAN, spec, báo cáo): tiếng Việt.
- Code, tên biến, comment kỹ thuật: tiếng Anh.
