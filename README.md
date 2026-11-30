# Hieu Recorder – Android CameraX starter

Cấu hình mục tiêu: camera trước, SD/480p, 30 FPS, bitrate video 600 kbps (low), AAC 64 kbps, MP4. Nếu camera không hỗ trợ SD, app chọn quality có độ phân giải gần 640x480 nhất trong danh sách CameraX báo hỗ trợ.

## Mở và build
1. Mở thư mục này bằng Android Studio (JDK 17, Android SDK Platform 35).
2. Sync Gradle.
3. Cài app lên máy Android, cấp quyền Camera + Microphone; nhấn **BẮT ĐẦU GHI**.
4. Ghi có thông báo foreground và nút **DỪNG GHI**. Video lưu vào `Movies/HieuRecorder`.

## Lưu ý
- Camera/microphone chỉ bắt đầu sau thao tác người dùng và quyền được cấp; foreground notification luôn hiển thị trong lúc ghi.
- Android và từng hãng máy có thể giới hạn camera/microphone khi app chạy nền. Hãy thử trên thiết bị thực.
- CameraX có thể điều chỉnh bitrate/FPS thực tế theo năng lực camera/encoder. 480p và 30 FPS là cấu hình yêu cầu, không phải cam kết phần cứng.
- Dọn file: video trong thư mục Movies/HieuRecorder cũ hơn 30 ngày được dọn khi app khởi chạy ghi và sau khi finalize. Để dọn hằng ngày kể cả không mở app, bổ sung WorkManager periodic worker.
- `cleanOldMedia()` chỉ xóa trong thư mục do app đặt; không xóa video ngoài thư mục này.
