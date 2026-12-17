# 全像拼图

一个使用 Java 原生 Android 开发的多图拼接应用。它从手机媒体库读取图片，支持一次选择多张图片，选择 1 至 6 列的宫格布局，并把每张图片按原始比例完整放入对应网格。

## 功能

- 点击「添加相册图片」并允许访问照片后，会进入应用内多选网格。可连续勾选任意数量，再点击「添加到拼图」一次加入
- Android 14 的“仅选择部分照片”授权也可以正常使用
- 支持分批添加，重复选择同一图片时会跳过。点击「清空」可开始新的拼图
- 1 至 6 列宫格，行数自动计算
- `FIT_CENTER` 完整显示每张图片，不裁剪内容
- 读取并应用照片的 EXIF 方向信息，导出后保持原图在相册中的方向
- PNG 无损导出到 `Pictures/全像拼图`
- 支持平衡 JPG 导出，最长边约 6000 像素，质量 88，在文件大小和清晰度之间取平衡
- 导出时按每格最大原图尺寸创建画布，尽量保留原始像素

## 构建

在项目根目录执行：

```powershell
$env:JAVA_HOME='E:\soft\AndroidStudio\I\jbr'
$env:ANDROID_HOME='E:\soft\AndroidStudio\SDK'
.\gradlew.bat assembleDebug --offline
```

生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

## 说明

为了避免 Android `Bitmap` 的单张图片尺寸和内存限制，导出画布的单边最大为 12000 像素。常见手机照片会按原始像素合成，超过这个边界时会按比例缩小，仍会保持每张图完整显示。
