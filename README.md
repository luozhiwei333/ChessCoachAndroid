# 金铲铲 AI 教练 Android 起步工程

这是一个**开发骨架**，不是完整可用的 AI 教练，也不是已经测试通过的 APK。

当前仅包含 Android 工程配置、主界面、悬浮窗权限入口和 MediaProjection 屏幕共享授权入口。屏幕帧读取、棋盘/棋子/装备视觉识别、阵容分析、云端 AI 服务、悬浮文字提醒均尚未实现。

## 构建

使用 Android Studio 打开本项目，安装 Android SDK 35，并使用 JDK 17。由于此压缩包未包含 Gradle Wrapper，请在 Android Studio 中按其提示配置 Gradle，或在有兼容 Gradle 版本的环境中构建。

## 隐私与安全

屏幕采集必须由用户明确授权。后续云端 AI 接口应部署在服务端，不能把 API 密钥写入 APK。
