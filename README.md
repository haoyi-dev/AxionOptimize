# AxionOptimize

Plugin Kotlin/JVM 21 thuộc AxionMC. Dự án dùng Maven, nhắm tới Paper API 1.21.1. Bản dựng cục bộ cần được thử trên máy chủ staging trước khi triển khai.

## Vận hành

- Dùng `/ao start` để bắt đầu lấy mẫu. Lệnh gọi lần hai dùng lại phiên hiện tại.
- Dùng `/ao scan` sau ít nhất một cửa sổ đo. Mặc định mỗi cửa sổ gồm 600 tick. TPS do Paper cung cấp, các percentile tính trên thời gian thực thi tick.
- Sau hai cửa sổ tải cao, AO thử một thay đổi. AO so sánh số người chơi, Chunk và Entity, yêu cầu P95 giảm ít nhất 5%, MSPT trung bình không tăng và P99 tăng tối đa 2%. Sau ba lần thử thất bại liên tiếp, phiên ngừng thử thêm.
- Khi TPS đo trong hai khoảng 40 tick liên tiếp xuống dưới 93% mục tiêu và MSPT cũng cao, AO có thể thử giảm tầm nhìn một Chunk tại world có người chơi và đang nạp Chunk. AO đánh giá lại sau 160 tick. Khi tải ổn định trở lại, AO hoàn trả từng mức.
- Cấu hình mới cho phép chỉnh tầm nhìn. Trên máy dùng cấu hình cũ, `/ao start rescue` cho phép phiên hiện tại điều chỉnh cả tầm nhìn và khoảng mô phỏng trong giới hạn sàn đã đặt. Profile SAFE khóa cả hai. `/ao stop` hoàn tác các thay đổi còn thuộc phiên.
- `/ao rollback` hoàn tác thay đổi gần nhất. `/ao stop` khôi phục các thay đổi còn thuộc phiên, dừng profiler và hủy listener. Khi giá trị hiện tại khác giá trị AO đã áp dụng, AO giữ giá trị hiện tại.
- `/ao profile` và `/ao debug` chỉnh phiên hiện tại. Sửa `config.yml` để lưu mặc định cho lần bật sau. `/ao reload` kết thúc phiên cũ trước khi đọc lại cấu hình.
- `/ao report` ghi `report.txt` trong thư mục dữ liệu Plugin. Lịch sử giữ tối đa 100 thay đổi. Một phiên JFR đang ghi có thể nhận sự kiện `org.yuan.AxionOptimization`.
- `/ao help` liệt kê lệnh theo quyền. Quyền quản trị mặc định dành cho OP. Có thể cấp riêng `axionoptimize.<lệnh>`.

## Giới hạn đo lường

Stack lấy theo thời gian thực và có thể chứa thời gian chờ. Bảng Plugin đếm số mẫu có main class đã biết xuất hiện trong stack. Báo cáo Heap sau GC thể hiện xu hướng của các lần GC quan sát được. Số liệu Chunk có ticket tính theo lượt lấy mẫu. Các số liệu này chưa xác định toàn bộ chi phí CPU, tổng số Chunk bị giữ hay nguyên nhân gốc của leak.

## Build và kiểm thử

### Agent tùy chọn

Build Agent bằng `mvn -f agent/pom.xml clean verify`. Đặt JAR ngoài thư mục plugins và thêm `-javaagent:AxionOptimize-Agent.jar` vào lệnh khởi động JVM. Trên staging 1.21.1, bật `optimization.experimental-varlong` rồi chạy `/ao reload` và `/ao start`. Theo dõi kết quả bằng `/ao history`. Agent kiểm tra tên lớp, descriptor, access flags, từng lệnh và đích nhảy trước khi thay thân hàm. JVM xác minh lớp khi retransform. Patch chỉ tính độ dài VarLong. AO vẫn khởi động được khi thiếu Agent.

### Entity và hiệu ứng

Với Agent trên 1.21.1, đặt `optimization.entity-agent: true` rồi dùng `/ao reload` và `/ao start`. Lệnh `/ao entities` hiển thị các patch thật sự áp dụng. Codec gói spawn dùng lại cùng một bộ mã hóa và đọc ID từ registry của từng kết nối. Với Hồi phục, Độc và Wither cấp I, Agent dùng chu kỳ cố định, các cấp khác đi qua logic gốc. `/ao stop` yêu cầu hoàn tác toàn bộ patch của phiên. Các patch đang ở giai đoạn thử nghiệm. Để giữ nguyên tầm nhìn và khoảng mô phỏng khi thử, chọn `/ao profile SAFE`.

### Phân tích retention

Đặt bản ghi JFR vào `plugins/AxionOptimize/retention.jfr` và chạy `/ao leaks jfr`. Bản ghi cần có `jdk.ObjectAllocationSample` để thống kê cấp phát. Đường giữ tham chiếu chỉ xuất hiện khi bản ghi có `jdk.OldObjectSample` kèm GC root. AO đọc trên worker và giới hạn đầu vào ở 128 MiB. `/ao leaks` kiểm tra thêm Thread còn giữ context ClassLoader của Plugin đã dừng ít nhất 30 giây.

### Tích hợp dọn tài nguyên

Plugin tích hợp khai báo phụ thuộc AO, dùng `ResourceLeases` từ Bukkit ServicesManager và đăng ký tài nguyên qua `register(owner, resource)` trên main thread. Kiểm tra kết quả đăng ký. Khi tự đóng tài nguyên, gọi `release` để hủy đăng ký. Khi Plugin dừng, AO gọi `close()` trên các tài nguyên còn đăng ký. Callback phải ngắn, idempotent và hợp lệ trên main thread.

Chạy `mvn clean verify` bằng JDK 21. Maven Surefire chạy JUnit 5. Các kiểm tra thuật toán, worker, JFR và lịch sử cũng có entry point cục bộ `org.yuan.axionOptimize.EngineChecks`. Kiểm thử này độc lập với máy chủ Minecraft.

