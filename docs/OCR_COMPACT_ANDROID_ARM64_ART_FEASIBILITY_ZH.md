# ARM64 原生 Android ART 云端复验可行性核查（2027-01-01）

## 结论
x86_64 Android ART 诊断已经真正通过（6056c27c / GitHub Actions 53161312180 / job 164622288346）。桌面 Linux ARM64 ORT Java JNI 也已有成功，但二者并不等价于 ARM64 Android ART/JNI。对当前标准、免费 `ubuntu-24.04-arm` 的官方工具与宿主机能力进行了独立核查：**当前不具备可直接执行硬件加速原生 ARM64 Android 模拟器的必要条件。** 不启动新 CI，不下载系统镜像/模拟器，不用付费、第三方云设备、跨架构翻译、TCG 软件模拟或非官方二进制作为替代；仍须等待现有独立 ARM64 Android 诊断在真实 ARM64 Android 设备执行（用户有空并明确同意时）。全部生产和真机测试包保持原状。

## 1. Google SDK 官方轻量元数据的实际读取证据

2027-01-01 对 Google 官方仓库 XML 实际通过 Python urllib 下载并以 ElementTree 解析（仅 XML）：

|目录|实际字节数|SHA256（当次目录快照）|
|---|---:|---|
|[repository2-3.xml](https://dl.google.com/android/repository/repository2-3.xml)|450183|352f67bfc17d846b95cd794866e6d13ee234ea20a2f4b37370471b78794f5665|
|[repository2-1.xml](https://dl.google.com/android/repository/repository2-1.xml)|395387|2bc88b47f725b3c9085e88b7e7e43ec2a9164a51bbea40130d33f1b6bea4806e|
|[AOSP default system images](https://dl.google.com/android/repository/sys-img/android/sys-img2-1.xml)|183268|ebf2d810d9e0c0b511ae49ee6e8c671a8fa67d210d06f5e3e068f83244ece435|
|[Google APIs system images](https://dl.google.com/android/repository/sys-img/google_apis/sys-img2-1.xml)|200128|ef65a22dfa163f80268897659e6769cb09dca63084ba8ccc0da5c2d8f68066f9|
|[Google Play system images](https://dl.google.com/android/repository/sys-img/google_apis_playstore/sys-img2-1.xml)|199191|f5c001b8755b5251abab367520deffca4be21fbfb0263a8d3666ddef8c2c6785|

- 新版 `repository2-3.xml` 中共15个 `emulator` 或 `emulators;...` remotePackage 条目（含 stable 和 preview；不是15个不同稳定版）。逐条检查了所有 `host-os=linux` 的 archive：15个，每个显式 `host-arch=x64`，**Linux aarch64 为0**。该目录并非忽略 ARM 字段：确实存在 `host-os=macosx,host-arch=aarch64`，部分 preview 还有 Windows aarch64。
- stable `emulator` 37.3.10（channel-0）Linux archive `emulator-linux_x64-16970787.zip`（350068887 bytes，SHA1 5f7314368fc6c05c937f6991bb4106214dc389e7）；preview 37.4.5（channel-2）Linux archive `emulator-linux_x64-17302827.zip`（353694848 bytes，SHA1 353722f5ea175d007df3dab42df06b362f51bead）。Next Generation `emulators;latest` 37.1.12（channel-2）Linux archive `emulator_linux_x64-17269585.zip`（113643153 bytes，SHA1 910640f6f515d5eb75e1f1f68ddeacdedfcbefd5）；同样无 Linux ARM64 archive。
- 旧版 `repository2-1.xml` 中也有15个相应条目，Linux archive 都明确为 x64 文件名、host-bits=64；单独 host-bits=64 不能证明 ARM64，所以以新版的明确 host-arch 为主。
- Android **guest** 镜像有现成 ARM64：`system-images;android-35;default;arm64-v8a` rev2，`arm64-v8a-35_r02.zip`（769099654 bytes，SHA1 2026a06409db630b56711afdbffb457c1dbaed49）。Google APIs/Play 的 arm64 和 16KB 版本也有元数据。**guest 镜像架构不代表有同架构的 Linux host emulator**，因此未下载。

供以后重新核对官方目录（仅 XML；未来目录可能改变）：
```python
import urllib.request
import xml.etree.ElementTree as ET

base = "https://dl.google.com/android/repository/"
def metadata(path):
    with urllib.request.urlopen(base + path, timeout=20) as f:
        raw = f.read(2_000_001)
    if len(raw) > 2_000_000:
        raise RuntimeError("Unexpected metadata size")
    return ET.fromstring(raw)

root = metadata("repository2-3.xml")
packages = [p for p in root.iter("remotePackage")
            if p.get("path") == "emulator" or p.get("path", "").startswith("emulators;")]
linux_host_archives = []
for p in packages:
    for archive in p.findall("./archives/archive"):
        if archive.findtext("host-os") == "linux":
            linux_host_archives.append((
                p.get("path"), p.findtext("revision/major"),
                archive.findtext("host-arch"), archive.findtext("complete/url")))
print("package_count", len(packages), "linux_archives", len(linux_host_archives))
for row in linux_host_archives:
    print(row)
print("Linux-native-ARM-host candidates",
      [r for r in linux_host_archives if r[2] in ("aarch64", "arm64")])
img = metadata("sys-img/android/sys-img2-1.xml")
for p in img.iter("remotePackage"):
    if p.get("path") == "system-images;android-35;default;arm64-v8a":
        print(p.get("path"), p.findtext("revision/major"),
              p.findtext("archives/archive/complete/size"),
              p.findtext("archives/archive/complete/checksum"),
              p.findtext("archives/archive/complete/url"))
```

## 2. 宿主机硬件加速独立限制
- [GitHub 官方 standard hosted runners 参考](https://docs.github.com/en/actions/reference/runners/github-hosted-runners) 有免费公开仓库 ARM64 Linux runner；[runner 概念](https://docs.github.com/en/actions/concepts/runners/github-hosted-runners) 明确 nested virtualization 不获一般官方支持。[Ubuntu ARM64 image 软件清单](https://github.com/actions/runner-images/blob/main/images/ubuntu/Ubuntu2404-Arm64-Readme.md) 本次页面 Image Version 20261213.212.1，未列 Android SDK（与 x64 image 的 Android 部分不同）。
- [官方 runner-images issue #14062](https://github.com/actions/runner-images/issues/14062) 已关闭 not planned。2026-08-20 contributor 明确说明标准 ARM64 hosted fleet 不向 guest VM 暴露 nested KVM 设备；只能由宿主机提供，容器或多装工具不能产生它。原生 ARM64 guest 需要同架构且暴露 KVM 的 ARM64 host。x86_64 KVM 不能直接运行 ARM64 guest。这里没有实测某个新的 ARM runner 的 /dev/kvm，结论依据当前公开维护说明以及独立 SDK 缺失的实际检查，而非伪称执行过 CI。
- [Android 官方 Emulator release notes — Emulator for ARM64 hosts](https://developer.android.com/studio/releases/emulator#emulator_for_arm64_hosts) 记载 Linux ARM64 emulator 源码交叉编译路径，仍明确依赖 KVM。源码可构建不等于当前 SDK manager 提供预编译 host binary，而且即使自行构建也无法解决 hosted ARM64 VM 没有 KVM 的独立限制。

## 3. 后续重开条件
等官方 SDK metadata 出现 native Linux aarch64 emulator archive，并且 GitHub 标准 ARM64 runner 文档或实际廉价 preflight 确认开放 /dev/kvm（read/write，真实 KVM ioctl / accelerator），再考虑独立、限时、metadata-only 预检；两条同时满足之前不下载数百MB到GB SDK 镜像、不浪费 CI。即使未来 ARM 模拟器成功，也不是当前用户手机的实际 OCR 时延、延迟保护和性能验证。用户现在无需测试，准备好的独立 ARM64 APK 路线仍为以后严谨的真实 ABI/ART 验证手段。保持1500ms安全限制、1350ms推理预算及所有可信度、识别/操作边界。
