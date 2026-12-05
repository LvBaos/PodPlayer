# Làm việc trên PC (Linux Mint), không cần Termux

## 1. Cài một lần
```bash
sudo apt install git gh unzip rsync
git config --global user.name "Tên bạn"
git config --global user.email "email@cuaban.com"
git config --global init.defaultBranch main
gh auth login          # GitHub.com > HTTPS > Yes > Login with a web browser
gh auth status         # kiểm tra
```

## 2. Clone repo về PC
```bash
mkdir -p ~/dev && cd ~/dev
gh repo clone PodPlayer
```

## 3. Cài lệnh `podupdate`
```bash
mkdir -p ~/bin
cp ~/dev/PodPlayer/scripts/podupdate.sh ~/bin/podupdate
chmod +x ~/bin/podupdate
```
Mở terminal mới (Mint tự thêm `~/bin` vào PATH). Nếu gõ `podupdate` báo không tìm thấy:
`echo 'export PATH="$HOME/bin:$PATH"' >> ~/.bashrc && source ~/.bashrc`.

## 4. Mỗi lần có bản mới
Tải file zip về `~/Downloads`, rồi:
```bash
podupdate ~/Downloads/PodPlayer-v0.9.zip "v0.9.0"
gh run watch                                   # xem build chạy
gh run download -n PodPlayer-debug-apk -D ~/Downloads/podapk
```
`podupdate` tự: pull bản mới nhất, chép đè file (xóa file thừa), commit, push.

## 5. Cài APK lên điện thoại
- Cách nhanh: chép `app-debug.apk` sang điện thoại (cáp, Drive, Telegram...) rồi mở file.
- Hoặc cắm cáp, bật *Tùy chọn nhà phát triển > Gỡ lỗi USB*, rồi:
  ```bash
  sudo apt install adb
  adb install -r ~/Downloads/podapk/app-debug.apk
  ```

## 6. (Tùy chọn) Build và chạy ngay trên PC
Repo đã có `gradlew`. Cách dễ nhất là **Android Studio**:
```bash
flatpak install flathub com.google.AndroidStudio
```
(hoặc tải từ developer.android.com/studio). Mở thư mục `~/dev/PodPlayer`, đợi Sync xong, cắm điện thoại, bấm Run.
Build bằng dòng lệnh (cần JDK 17 + Android SDK): `./gradlew assembleDebug`.

## 7. Phát hành bản ký
Xem `docs/RELEASING.md`. Rồi: `git tag v0.9.0 && git push origin v0.9.0`.
