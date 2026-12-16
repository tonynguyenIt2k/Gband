# BandNav 11 — Ứng dụng đồng hồ Xiaomi Vela QuickApp (.rpk)

Thư mục này chứa mã nguồn **Xiaomi Vela QuickApp** (`com.aistudio.bandnav.vela`) dành cho **Xiaomi Smart Band 11 (`212×520`)** và **Mi Band 9/10 (`192×490`)** để hiển thị toàn màn hình bản đồ tối giống Google Maps (biển tốc độ `50`, tuyến đường màu xanh, mũi tên rẽ và tên đường).

## Cách đóng gói thành file `.rpk` và cài lên Mi Band 11

1. Tải và mở **AIoT IDE (Xiaomi Vela QuickApp Studio)** từ cổng nhà phát triển Xiaomi Vela (`iot.mi.com/vela/quickapp`).
2. Mở thư mục `vela-bandnav-app/` trong AIoT IDE.
3. Chạy lệnh build để xuất tệp `.rpk`:
   ```bash
   npm install
   npm run release
   ```
   Tệp `.rpk` sẽ được tạo trong thư mục `dist/`.
4. Cài tệp `.rpk` lên **Xiaomi Smart Band 11** bằng **Notify for Xiaomi**, **Mi Band Toolbox** hoặc công cụ cài QuickApp hỗ trợ **Xiaomi AuthKey** của tài khoản Mi Fitness.
5. Mở app Android **BandNav 11** → nhập **Xiaomi AuthKey** trong màn hình **Đồng hồ → Cài đặt BandNav (.rpk)** → bắt đầu dẫn đường bằng **Google Maps**.
