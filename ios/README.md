# 全像拼图 iOS

SwiftUI 原生实现，支持 iOS 16 及以上的 iPhone。

- 系统照片选择器按勾选顺序批量导入，可分批添加。
- 1 至 6 列宫格，照片保持原始比例及 EXIF 方向。
- 紧密拼接每一行，照片边缘相互贴合，不产生列间白缝。
- 支持高清 PNG 和平衡 JPG（JPEG 质量 88），根据成品尺寸和设备内存适当缩放。
- 支持保存到照片相册以及通过系统分享菜单保存到其他位置。

## 构建和安装

在 macOS 上使用 Xcode 打开 `PixelCollage.xcodeproj`。选择自己的开发者团队和目标设备，然后运行。

GitHub Actions 的 `Build iOS IPA` 工作流也可以生成未签名 IPA，下载工作流产物中的 IPA 文件，并通过具有有效 Apple 签名的侧载工具安装。未签名 IPA 需要先签名才能安装到普通 iPhone。
