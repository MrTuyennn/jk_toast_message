# jk_toast_message_example

App demo cho plugin `jk_toast_message`.

```sh
cd example
flutter run
```

Các nút trong màn hình demo:

| Nút | Hành vi |
| --- | --- |
| Đổi account | Toast có avatar + 1 dòng (kiểu "Đã chuyển sang …") |
| Toast 2 dòng | Có `subtitle` |
| Không avatar | Chỉ text |
| Avatar URL | Tải avatar từ mạng |
| dismissOnTap=false | Chạm không đóng toast |
| Dismiss | Gọi `PillToast.dismiss()` |

Có thêm chọn theme (system / dark / light), công tắc `liveBackdrop` và log các sự kiện
`tap` / `longPress` / dismiss reason.
