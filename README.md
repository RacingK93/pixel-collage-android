# 全像拼图

全像拼图是一款原生 Android 和 iOS 照片拼接应用。它从手机媒体库读取图片，支持一次选择多张图片，选择 1 至 6 列的宫格布局，并把每张图片按原始比例完整放入对应网格。

## 下载

在 [GitHub Releases](https://github.com/RacingK93/pixel-collage-android/releases/latest) 下载最新版本。

发布新版本时创建并推送版本标签即可，GitHub Actions 会自动编译 APK、IPA 并创建 Release。

```bash
git tag v1.4.2
git push origin v1.4.2
```

| 平台 | 安装包 | 系统要求 |
| --- | --- | --- |
| Android | `pixel-collage-android-*.apk`，下载后安装 | Android 10 及以上 |
| iPhone | `pixel-collage-ios-*-unsigned.ipa`，使用有效的 Apple 签名后安装 | iOS 16 及以上 |

## 功能

- 点击「添加相册图片」并允许访问照片后，会进入应用内多选网格。可连续勾选任意数量，再点击「添加到拼图」一次加入
- Android 14 的“仅选择部分照片”授权也可以正常使用，iOS 使用系统照片选择器
- 支持分批添加，重复选择同一图片时会跳过。点击「清空」可开始新的拼图
- 1 至 6 列宫格，行数自动计算
- 紧密拼接布局，行内自动按原比例分配宽度，图片之间不留白缝
- 完整显示每张图片，不裁剪内容，末行不足设定列数时也会填满整行
- 读取并应用照片的 EXIF 方向信息，导出后保持原图在相册中的方向
- PNG 无损导出到 `Pictures/全像拼图`
- 支持平衡 JPG 导出，最长边约 6000 像素，质量 88，在文件大小和清晰度之间取平衡
- 根据每行照片的实际尺寸创建画布，尽量保留原始像素

## Android 构建

在项目根目录执行：

```powershell
$env:JAVA_HOME='E:\soft\AndroidStudio\I\jbr'
$env:ANDROID_HOME='E:\soft\AndroidStudio\SDK'
.\gradlew.bat assembleDebug --offline
```

生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

## iOS 构建

iOS 版本使用 SwiftUI 开发，源码在 [ios](ios)，可通过 Xcode 或 GitHub Actions 编译。详情见 [iOS 构建和签名说明](ios/README.md)。

## 说明

为适应手机内存及图片尺寸限制，高清 PNG 的最长边上限为 12000 像素，平衡 JPG 为 6000 像素。两个平台都会根据设备内存调整画布像素数量。超出这些限制时会按比例缩小，保持每张图片完整显示。
