# Phát hành bản signed (app-release)

Android chỉ cài/cập nhật được khi APK được ký. **Một khóa (keystore) dùng mãi mãi cho app này** — mất khóa là
người dùng không thể update, phải gỡ cài lại.

> Lưu ý: applicationId hiện là `com.baos.podplayer`. Đổi applicationId = app mới, người dùng phải gỡ bản cũ và cài lại.

## 1. Tạo keystore (làm 1 lần, trên Linux Mint)

```bash
sudo apt install openjdk-17-jdk-headless      # có sẵn lệnh keytool
mkdir -p ~/keys && cd ~/keys
keytool -genkeypair -v -keystore podplayer-release.jks -alias podplayer \
  -keyalg RSA -keysize 4096 -validity 36500 -storetype PKCS12
```
- Đặt mật khẩu mạnh, **dùng cùng một mật khẩu cho store và key** (PKCS12 bắt buộc như vậy).
- Các câu hỏi tên/tổ chức tùy ý.
- **Sao lưu file .jks + mật khẩu** ở 2 nơi (USB, password manager). Không bao giờ commit lên GitHub
  (.gitignore đã chặn `*.jks` và `keystore.properties`).

## 2. Build release trên máy (tùy chọn)

Tạo `keystore.properties` ở thư mục gốc project:
```
storeFile=/home/TENBAN/keys/podplayer-release.jks
storePassword=MAT_KHAU
keyAlias=podplayer
keyPassword=MAT_KHAU
```
Rồi chạy `gradle assembleRelease` (hoặc Android Studio: Build > Generate Signed App Bundle / APK).
File ra: `app/build/outputs/apk/release/app-release.apk`.
Không có keystore thì ra `app-release-unsigned.apk` (không cài được).

## 3. Build release tự động trên GitHub

Đưa keystore lên GitHub Secrets (bằng gh):
```bash
base64 -w0 ~/keys/podplayer-release.jks | gh secret set KEYSTORE_BASE64
gh secret set KEYSTORE_PASSWORD        # dán mật khẩu rồi Enter
gh secret set KEY_PASSWORD             # cùng mật khẩu đó
gh secret set KEY_ALIAS --body podplayer
```

Phát hành:
```bash
git add -A && git commit -m "Release 0.5.0"
git tag v0.5.0
git push origin main --tags
```
Workflow **Release (signed)** sẽ build, ký, kiểm tra chữ ký bằng `apksigner verify`, rồi đưa
`PodPlayer-0.5.0.apk`, `PodPlayer-0.5.0.aab` và `SHA256SUMS.txt` lên trang Releases.

Bản kế tiếp: tăng `versionCode` (+1) và `versionName` trong `app/build.gradle.kts`, rồi tag `v0.5.1`...

## 4. Kiểm tra chữ ký

```bash
~/Android/Sdk/build-tools/*/apksigner verify --print-certs PodPlayer-0.5.0.apk
sha256sum -c SHA256SUMS.txt
```

## 5. Ghi chú

- Google Play: upload file `.aab`, bật Play App Signing (khóa của bạn thành "upload key").
- Muốn thu nhỏ APK: đặt `isMinifyEnabled = true` trong `buildTypes.release` và thêm `proguard-rules.pro`
  (chưa bật ở 0.5 vì chưa test R8).
