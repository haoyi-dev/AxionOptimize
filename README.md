# AxionOptimize

Plugin Kotlin/JVM 21 thuộc AxionMC. Dự án dùng Maven, nhắm tới Paper API 1.21.1. Bản dựng cục bộ cần được thử trên máy chủ staging trước khi triển khai.

## Vận hành

- Dùng `/ao start` để bắt đầu lấy mẫu. Lệnh gọi lần hai dùng lại phiên hiện tại.
- Dùng `/ao scan` sau ít nhất một cửa sổ đo. Mặc định mỗi cửa sổ gồm 600 tick. TPS do Paper cung cấp, các percentile tính trên thời gian thực thi tick.
- Sau hai cửa sổ tải cao, AO thử một thay đổi. AO so sánh số người chơi, Chunk và Entity, yêu cầu P95 giảm ít nhất 5%, MSPT trung bình không tăng và P99 tăng tối đa 2%. Sau ba lần thử thất bại liên tiếp, phiên ngừng thử thêm.
- Mặc định AO chỉ giảm tần suất lấy stack của chính AO. Quản trị viên có thể cho phép giảm tầm nhìn hoặc khoảng mô phỏng theo từng world trong `config.yml`. Mỗi lần chỉ giảm một Chunk, có ngưỡng sàn và cooldown. Profile SAFE luôn khóa hai thay đổi này.
- `/ao rollback` hoàn tác thay đổi gần nhất. `/ao stop` khôi phục các thay đổi còn thuộc phiên, dừng profiler và hủy listener. Khi giá trị hiện tại khác giá trị AO đã áp dụng, AO giữ giá trị hiện tại.
- `/ao profile` và `/ao debug` chỉnh phiên hiện tại. Sửa `config.yml` để lưu mặc định cho lần bật sau. `/ao reload` kết thúc phiên cũ trước khi đọc lại cấu hình.
- `/ao report` ghi `report.txt` trong thư mục dữ liệu Plugin. Lịch sử giữ tối đa 100 thay đổi. Một phiên JFR đang ghi có thể nhận sự kiện `org.yuan.AxionOptimization`.
- `/ao help` liệt kê lệnh theo quyền. Quyền quản trị mặc định dành cho OP. Có thể cấp riêng `axionoptimize.<lệnh>`.

## Giới hạn đo lường

Stack lấy theo thời gian thực và có thể chứa thời gian chờ. Bảng Plugin đếm số mẫu có main class đã biết xuất hiện trong stack. Báo cáo Heap sau GC thể hiện xu hướng của các lần GC quan sát được. Số liệu Chunk có ticket tính theo lượt lấy mẫu. Các số liệu này chưa xác định toàn bộ chi phí CPU, tổng số Chunk bị giữ hay nguyên nhân gốc của leak.

Engine dùng Paper API và MXBeans. Tầm nhìn và khoảng mô phỏng có kiểm tra phiên bản 1.21.1. Cần kiểm thử riêng cho Paper/Purpur, workload thực tế, nhiều world và thay đổi cấu hình đồng thời. Chưa có adapter NMS/ASM, Java Agent, tích hợp Spark hoặc scheduler cho Folia.

## Build và kiểm thử

Chạy `mvn clean verify` bằng JDK 21. Maven Surefire chạy JUnit 5. Các kiểm tra thuật toán, worker, JFR và lịch sử cũng có entry point cục bộ `org.yuan.axionOptimize.EngineChecks`. Kiểm thử này độc lập với máy chủ Minecraft.

