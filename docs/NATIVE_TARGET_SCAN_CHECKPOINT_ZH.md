# CC 独立未完成诊断检查点

基线 ee347bade4851f1a497cc5f4502b01023cce2672。原1.95GB固定录像和原识字模型SHA已在本地核对，1600×720每秒顺序扫描已至少到900秒；完整1933帧与候选结果尚待核验。只保存可复现的离线源代码，不保存像素、原视频、模型或任何身份/购买标签。执行 `python tools/board/triage_native_target_leads.py 原录像.mp4 原识字模型目录`（NumPy、Pillow、OpenCV、ORT1.21.1、PyYAML、ffmpeg），待全文输出与人工复核后才可将脚本和结果纳入开发分支。不能作为生产、训练或实际购买证据。
