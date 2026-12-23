# TG 视频（Telegram 视频客户端，电视盒子 / 平板通用）

在电视盒子上用遥控器、在平板上用触屏浏览和播放 Telegram 里的视频。这是非官方的第三方客户端，基于 Telegram 官方的 [TDLib](https://github.com/tdlib/td)。

- **来源**：自己加入的频道、群组、私聊，以及收藏夹（Saved Messages）；归档的对话也会列出
- **视频**：普通视频消息，以及以文件形式发送的视频（mp4 / mkv / webm 等）
- **连续播放**：从点开的视频开始，按列表顺序（从新到旧）一个接一个播；快到列表末尾时自动加载更多。播不了的视频会自动跳过
- **边下边播**：点开几秒就能开始播放，可以拖动进度条，拖到哪里就从哪里开始下载
- **缓存**：下载过的部分保存在本机，总量超过 4 GB 或 30 天没看的会被自动清理
- **搜索**：对话列表里按名字搜索（也能搜到没加入的公开频道/群），对话里按文字搜索视频
- **登录**：只支持扫码登录（手机 Telegram → 设置 → 设备 → 连接桌面设备）。开了两步验证的账号，扫码后在界面上输入密码
- **解码**：由系统负责。HK1 Box 上 H.264 / VP9（1080p 以内）是硬解；HEVC 没有硬解，会用软解，可能卡顿

## 操作

| | 遥控器 | 触屏 / 鼠标 |
|---|---|---|
| 选择 | 方向键移动（选中的卡片放大、白色边框），确定键打开 | 点击 |
| 返回 | 返回键 | 系统返回手势 / 返回键 |
| 播放 / 暂停 | 确定键 | 点一下画面调出控制栏，点暂停按钮 |
| 快退 / 快进 10 秒 | 左 / 右键（按住连续跳） | 控制栏上的 ⟲ / ⟳ 按钮，或拖进度条 |
| 上一个 / 下一个视频 | 控制栏上的 ⏮ / ⏭ 按钮，或遥控器的上一曲 / 下一曲键 | 控制栏上的 ⏮ / ⏭ 按钮 |
| 显示控制栏 | 上 / 下键、菜单键 | 点一下画面 |

控制栏显示时，方向键在控制栏的按钮和进度条之间移动；在进度条上按左 / 右键也是一次跳 10 秒。按返回键先关掉控制栏，再按一次退出播放。

同一个安装包在电视盒子和平板上都能用：电视桌面（Leanback）和普通桌面都能看到这个 App，布局按屏幕宽度自动调整列数，播放时自动横屏。

## 编译

### 1. 申请 Telegram API 凭据
到 <https://my.telegram.org> → API development tools 创建一个应用，得到 `api_id` 和 `api_hash`。**不要把它们提交进仓库。**

- **本地编译**：写在 `local.properties` 里（这个文件不入库）：
  ```properties
  sdk.dir=<Android SDK 路径>
  tg.apiId=1234567
  tg.apiHash=0123456789abcdef0123456789abcdef
  ```
- **GitHub Actions 编译**：在仓库 Settings → Secrets and variables → Actions 里添加 `TG_API_ID` 和 `TG_API_HASH`。

注意：凭据会编进 APK，别人可以从 APK 里反编译出来。所有第三方 Telegram 客户端都是这样，但如果你公开发布 APK，最好知道这一点。没有配置凭据编出来的 APK 能装能打开，但只会显示"没有配置 api_id"。

### 2. 准备 TDLib
TDLib 官方不提供 Android 预编译包，要自己编，只编 arm64-v8a。TDLib 的版本固定在 `.github/workflows/build.yml` 里的 `TDLIB_COMMIT`。编出来的 Java 绑定（`TdApi.java`、`Client.java`）和 `libtdjni.so` 放在 `tdlib/`（这个目录不入库）。两种方式任选：

**本地编译（Linux 或 WSL，不需要 root）**：
```bash
./build-tdlib.sh                       # 工作目录默认是 ~/tgtv-build
```
脚本会下载 CMake（约 50 MB）、Android NDK r23c（约 1 GB）、TDLib 和 OpenSSL 的源码，在 16 核机器上大约 10 分钟编完，结果直接放进 `tdlib/`。需要 git、curl、unzip、make、perl、g++、gperf 这些工具。在 Windows 上用 WSL 跑这个脚本就行。

**GitHub Actions 编译**：`build.yml` 里的 `tdlib` 任务会编同样的东西（有缓存，只在 `TDLIB_COMMIT` 变化时重编），作为构建产物 `tdlib-android` 上传，里面是 `tdlib.zip`。下载后解压到仓库根目录：
```bash
gh run download <run-id> -n tdlib-android -D /tmp/tdlib
unzip /tmp/tdlib/tdlib.zip -d .
```
要升级 TDLib，改 workflow 里的 `TDLIB_COMMIT` 就行。

### 3. 编译 APK
需要 JDK 17 以上和 Android SDK（compileSdk 35）：
```bash
./gradlew assembleRelease
```
产物在 `app/build/outputs/apk/release/app-release.apk`。环境变量 `KEYSTORE`（keystore 文件路径）设了就用它签名，否则用本机的 debug 密钥。密码和别名默认是 Android debug 密钥的固定值（`android` / `androiddebugkey`），所以直接用某台电脑的 `debug.keystore` 时什么都不用再设；用别的密钥时再设 `KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。

GitHub Actions 里只需要一个 Secret：`KEYSTORE_BASE64`，内容是 keystore 文件的 base64。用本机的 debug 密钥时（这样 CI 编的版本能直接覆盖本机编的版本）：
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\.android\debug.keystore")) | Set-Clipboard
```
把剪贴板内容粘贴到仓库 Settings → Secrets and variables → Actions 里新建的 `KEYSTORE_BASE64`。这个文件就是你的签名身份，不要放进仓库。用别的密钥时另外再加 `KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD` 三个 Secret。

推送到 main 后 GitHub Actions 会自动编译，APK 在构建产物 `tg-tv-<版本>` 里。推送 `v<版本>` 标签（例如 `v1.0`）会自动发布一个 Release。

## 安装
```bash
adb connect <盒子 IP>:5555
adb install tg-tv-1.0.apk
```
平板上直接打开 APK 安装。只有 arm64 版本，32 位设备装不了。

从播放器返回视频列表时，焦点会停在刚才播放的那个视频上。

这个 App 最初是为 [HK1 Box 的 AOSP 14 ROM](https://github.com/bidabrain/HK1box-AOSP) 做的，但在任何 Android 8 以上的 arm64 电视盒子、平板、手机上都能用。

## 代码结构
```
app/src/main/java/com/hk1box/tgtv/
  App.kt, MainActivity.kt        启动 TDLib；登录 → 对话列表 → 视频网格的导航
  tg/Tg.kt                       TDLib 客户端：登录状态机（扫码）、对话缓存、请求封装、缓存清理
  tg/Chats.kt                    对话列表加载、分类（频道/群组/私聊/收藏夹）、搜索
  tg/Videos.kt                   从消息里取视频；按消息 ID 合并"视频"和"视频文件"两路搜索做分页
  tg/Playlist.kt                 视频列表交给播放器做连续播放，以及把最后播放的视频交回列表
  tg/Images.kt                   缩略图和头像（经 TDLib 下载、解码、内存缓存）
  player/TdlibDataSource.kt      边下边播：Media3 DataSource，按读取位置让 TDLib 从对应偏移下载
  player/PlayerActivity.kt       全屏播放器（Media3 ExoPlayer + PlayerView）和遥控器按键
  ui/                            Compose 界面：登录、对话列表、视频网格、通用组件（焦点卡片等）
```
