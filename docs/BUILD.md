# 从源码构建环流

## 构建手表应用

需要 Python 3.10+、JDK 17+ 和 Android SDK。请将 JDK 的 bin 加入 PATH，设置 ANDROID_SDK_ROOT 或 ANDROID_HOME，安装 Android 36 平台及 Build-Tools 36.0.0。构建脚本调用 AAPT2、javac、D8、zipalign 和 apksigner。

在项目根目录运行以下命令。若使用 Release 页的 `Huanliu-1.2.0-source.zip`，已有 ARMv7 和 ARM64 构建依赖和对应源码，可离线执行。GitHub 自动生成的 Source code 压缩包仅含仓库文件。

```sh
python scripts/fetch.py --sources
python build.py
```

下载脚本从上游获取固定版本，已存在且 SHA-256 匹配的文件会直接复用。Mihomo 使用官方 Android ARMv7 和 ARM64 可执行文件，解压后原样放入 APK。SnakeYAML Engine 从 Maven Central 获取。哈希和数据版本见 [fetch.py](../scripts/fetch.py)，第三方授权见 [NOTICE.txt](../licenses/NOTICE.txt)。

输出为 `build/Huanliu-1.2.0-universal.apk`。首次构建会在 `.sign` 生成本地签名材料，可通过 HUANLIU_SIGNING_DIR 指定仓库外的私有目录。请离线备份密钥和密码，切勿上传。自行构建的密钥与公开发行包不同，不能覆盖安装对方签名的 APK。更换签名前请停止代理并保留原始配置，卸载会清空本地数据。

## Windows 助手

先在 64 位 Windows 上构建 APK，并确保 .NET Framework 4 系列的 csc.exe 可用。然后运行以下命令。

```powershell
python desktop/compile.py
```

将生成的 `build/Huanliu-Setup.exe` 和对应 APK 放在同一目录。助手内置本次 APK 的 SHA-256，重新构建 APK 后也要重编助手。安装和授权时会核对摘要。Android SDK Platform-Tools 由用户单独获取。

## 运行测试

```sh
python tests/run.py
```

该命令检查配置库行为。在 Windows 上还会编译 C# 发送端，验证与 Java 接收端之间的传输。要同时检查真实内核的 HTTP 和 SOCKS5 路径，可在 Windows 上执行下面三步。

```powershell
python scripts/fetch.py --windows-test
Expand-Archive -LiteralPath vendor/mihomo-windows-amd64-compatible-v1.19.35.zip -DestinationPath build/host
python tests/run.py build/host/mihomo-windows-amd64-compatible.exe
```

手表端使用一次性的 438 × 438、340 dpi、x86_64 Wear OS API 36 模拟器。将 adb 加入 PATH，默认目标为 emulator-5554，也可设置 ANDROID_SERIAL。请使用未安装环流的空白模拟器。测试只使用本地合成节点，覆盖导入、收藏、跨配置切换、HTTP CONNECT 转发和定时停止。指定 `--upgrade-from` 和同签名的旧版模拟器 APK 可额外验证 1.0 或 1.1 升级。

```sh
python scripts/fetch.py --emulator
python build.py --emulator
python tests/watch.py
python tests/displays.py
```

最后的可选测试在专用模拟器上依次模拟 396、432、438、450、480、498 像素圆屏，验证首页和旋转输入，退出后恢复模拟器显示设置。云端测试另外使用 API 36、37.0、37.2 系统映像。

[持续集成](../.github/workflows/verify.yml)在独立的 Windows 和 Linux 运行环境中使用临时密钥，不依赖发布签名或真实订阅。
